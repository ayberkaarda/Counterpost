// Load scenarios for the public API. See docs/benchmarks.md; run them with load/run.sh.
import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';

const api = __ENV.API;
const scenario = __ENV.SCENARIO;
const run = __ENV.RUN;
const ACCOUNTS = scenario === 'transfers-two-accounts' ? 2 : 1000;
const START_BALANCE = 1_000_000_000;

const refused = new Counter('refused');

export const options = {
  scenarios: {
    load: { executor: 'constant-vus', vus: Number(__ENV.VUS || 64), duration: __ENV.DURATION || '20s' },
  },
  setupTimeout: '120s',
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
  thresholds: { checks: ['rate==1'], 'http_req_duration{op:main}': [], 'http_reqs{op:main}': [] },
};

const account = (i) => `L-${run}-${i}`;

function call(token, path, key, body, op = 'main') {
  return http.post(`${api}${path}`, JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, 'Idempotency-Key': key },
    tags: { op, name: path.replace(/pay_[0-9A-Z]+/, '{id}') },
  });
}

export function setup() {
  const response = http.post(
    `${__ENV.AUTH}/realms/counterpost/protocol/openid-connect/token`,
    { grant_type: 'client_credentials', client_id: 'demo-service', client_secret: 'demo-service-secret' },
  );
  const token = response.json('access_token');
  const post = (path, key, body) => ({
    method: 'POST',
    url: `${api}${path}`,
    body: JSON.stringify(body),
    params: {
      headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}`, 'Idempotency-Key': key },
      tags: { op: 'setup' },
    },
  });
  for (const step of ['open', 'fund']) {
    for (let from = 0; from < ACCOUNTS; from += 50) {
      const requests = [];
      for (let i = from; i < Math.min(from + 50, ACCOUNTS); i++) {
        requests.push(
          step === 'open'
            ? post('/v1/accounts', `${account(i)}-open`, { id: account(i), currency: 'EUR', name: 'Load test' })
            : post('/v1/deposits', `${account(i)}-fund`, { accountId: account(i), amount: START_BALANCE, currency: 'EUR' }),
        );
      }
      for (const r of http.batch(requests)) {
        if (r.status !== 201) throw new Error(`Setup failed: ${r.status} ${r.body}`);
      }
    }
  }
  return { token };
}

export default function ({ token }) {
  const n = exec.scenario.iterationInTest;
  const key = `${run}-${n}`;
  const from = Math.floor(Math.random() * ACCOUNTS);
  const to = (from + 1 + Math.floor(Math.random() * (ACCOUNTS - 1))) % ACCOUNTS;
  const amount = 1 + Math.floor(Math.random() * 1000);
  const responses = [];

  if (scenario.startsWith('transfers')) {
    responses.push(
      call(token, '/v1/transfers', key, { fromAccountId: account(from), toAccountId: account(to), amount, currency: 'EUR' }),
    );
  } else if (scenario === 'deposits') {
    responses.push(call(token, '/v1/deposits', key, { accountId: account(from), amount, currency: 'EUR' }));
  } else if (scenario === 'payments') {
    const held = call(token, '/v1/payments', key, {
      payerAccountId: account(from), payeeAccountId: account(to), amount, currency: 'EUR',
    });
    responses.push(held);
    if (held.status === 201) {
      responses.push(call(token, `/v1/payments/${held.json('id')}/captures`, `${key}-c`, {}));
    }
  } else if (scenario === 'repeats') {
    // Every request is sent with one of 100 keys, so nearly all of them are repetitions.
    const i = n % 100;
    responses.push(call(token, '/v1/deposits', `${run}-repeat-${i}`, { accountId: account(i), amount: 5, currency: 'EUR' }));
  } else {
    throw new Error(`Unknown scenario ${scenario}`);
  }
  for (const r of responses) {
    if (r.status !== 201) refused.add(1, { status: String(r.status) });
    check(r, { 'answered 201': (x) => x.status === 201 });
  }
}

export function handleSummary(data) {
  const time = data.metrics['http_req_duration{op:main}'].values;
  const requests = data.metrics['http_reqs{op:main}'].values;
  const seconds = Number((__ENV.DURATION || '20s').replace('s', ''));
  const failed = data.metrics.checks.values.fails;
  const cell = (v) => v.toFixed(1);
  return {
    stdout: `| ${scenario} | ${__ENV.VUS || 64} | ${Math.round(requests.count / seconds)} | ${cell(time.med)} | ${cell(time['p(95)'])} | ${cell(time['p(99)'])} | ${failed} |\n`,
  };
}
