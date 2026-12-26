package dev.counterpost.reconciliation;

import dev.counterpost.domain.Money;
import dev.counterpost.domain.Reconciliation.FileLine;
import dev.counterpost.web.ApiException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpStatus;

/**
 * Reads the settlement file: a header and one line per movement, for example {@code STL-1216-0093,txn_…,20500,EUR}. The
 * amount is in minor units, positive for money that came in. A file with any bad line is refused as a whole.
 */
final class SettlementFile {

    static final String HEADER = "line_id,transaction_id,amount,currency";

    static final int MAX_LINES = 100_000;

    private static final int MAX_PROBLEMS = 5;
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");
    private static final Pattern AMOUNT = Pattern.compile("-?[0-9]{1,15}");

    private SettlementFile() {}

    static List<FileLine> parse(String text) {
        List<String> rows = text.strip().lines().toList();
        if (rows.isEmpty() || !rows.getFirst().strip().equals(HEADER)) {
            throw invalid("The first line must be: " + HEADER);
        }
        if (rows.size() - 1 > MAX_LINES) {
            throw invalid("The file has more than " + MAX_LINES + " lines.");
        }
        List<FileLine> lines = new ArrayList<>(rows.size());
        List<String> problems = new ArrayList<>();
        Set<String> lineIds = new HashSet<>();
        for (int i = 1; i < rows.size() && problems.size() < MAX_PROBLEMS; i++) {
            String[] fields = rows.get(i).strip().split(",", -1);
            String problem = problem(fields);
            if (problem == null && !lineIds.add(fields[0])) {
                problem = "line_id " + fields[0] + " appears twice";
            }
            if (problem == null) {
                lines.add(new FileLine(fields[0], fields[1], Money.of(Long.parseLong(fields[2]), fields[3])));
            } else {
                problems.add("Line " + (i + 1) + ": " + problem + ".");
            }
        }
        if (!problems.isEmpty()) {
            throw invalid(String.join(" ", problems));
        }
        return lines;
    }

    private static String problem(String[] fields) {
        if (fields.length != 4) {
            return "expected 4 fields, found " + fields.length;
        }
        if (!ID.matcher(fields[0]).matches()) {
            return "bad line_id";
        }
        if (!ID.matcher(fields[1]).matches()) {
            return "bad transaction_id";
        }
        if (!AMOUNT.matcher(fields[2]).matches()) {
            return "the amount must be an integer in minor units";
        }
        return dev.counterpost.web.ValidCurrency.Validator.isKnown(fields[3]) ? null : "unknown currency";
    }

    private static ApiException invalid(String detail) {
        return new ApiException(HttpStatus.BAD_REQUEST, "invalid_file", detail);
    }
}
