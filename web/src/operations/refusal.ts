import { Refused } from '../api/client';
import { SessionUnavailable } from '../auth/session';

/**
 * What a refusal means for the person at the screen. The service writes amounts in minor units into some of its
 * messages, so the frequent ones get their own words here.
 */
const WORDS: Record<string, string> = {
  insufficient_funds: 'There is not enough available on the account. Nothing was moved.',
  balance_limit_exceeded: 'The balance would be larger than the ledger can store. Nothing was moved.',
  payment_not_authorized:
    'The hold is no longer open: it was captured, voided or has expired. Nothing was moved.',
  payment_not_captured: 'There is nothing to refund on this payment. Nothing was moved.',
  amount_exceeds_hold: 'The amount is larger than the hold. Nothing was moved.',
  amount_exceeds_capture: 'Less can be refunded than you asked for. Nothing was moved.',
  file_too_large: 'The file is larger than 10 MB. Nothing was compared.',
};

export function refusalText(error: unknown): string {
  if (error instanceof SessionUnavailable) return `${error.message} Nothing was sent. Try again in a moment.`;
  if (!(error instanceof Refused)) return error instanceof Error ? error.message : String(error);
  if (error.status === 403) return 'Your user may not do this. Nothing was changed.';
  return WORDS[error.code] ?? error.message;
}

/** The service puts the problems of all bad lines into one text: "Line 2: … Line 7: …". */
export function badLines(error: unknown): string[] {
  if (!(error instanceof Refused) || error.code !== 'invalid_file') return [];
  return error.message.split(/ (?=Line \d+: )/).filter((line) => /^Line \d+: /.test(line));
}
