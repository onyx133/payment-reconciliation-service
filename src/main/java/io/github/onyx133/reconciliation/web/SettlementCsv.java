package io.github.onyx133.reconciliation.web;

import io.github.onyx133.reconciliation.domain.Reconciler.Settlement;
import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

final class SettlementCsv {
    static final int MAX_FILE_BYTES = 256 * 1024;
    private static final int MAX_RECORDS = 1000;
    private static final List<String> HEADER = List.of("order_reference", "amount_minor", "currency");
    private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_-]{0,63}");
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,19}");
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");

    private SettlementCsv() {}

    static List<Settlement> parse(byte[] contents) {
        try (var parser = CSVFormat.RFC4180.parse(new StringReader(decode(contents)))) {
            var records = parser.iterator();
            if (!records.hasNext() || !records.next().toList().equals(HEADER)) {
                throw badRequest("The CSV header must be order_reference,amount_minor,currency.");
            }
            List<Settlement> settlements = new ArrayList<>();
            while (records.hasNext()) {
                if (settlements.size() == MAX_RECORDS) {
                    throw badRequest("A settlement file can contain at most 1,000 data records.");
                }
                settlements.add(parseRecord(records.next()));
            }
            return List.copyOf(settlements);
        } catch (CharacterCodingException e) {
            throw badRequest("The settlement file must contain valid UTF-8.");
        } catch (IOException | UncheckedIOException e) {
            throw badRequest("The settlement file contains malformed CSV.");
        }
    }

    private static String decode(byte[] contents) throws CharacterCodingException {
        String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(contents)).toString();
        return text.startsWith("\uFEFF") ? text.substring(1) : text;
    }

    private static Settlement parseRecord(CSVRecord record) {
        if (record.size() != HEADER.size()) {
            throw badRequest("CSV record " + record.getRecordNumber() + " must have three fields.");
        }
        String reference = record.get(0);
        String amount = record.get(1);
        String currency = record.get(2);
        if (!REFERENCE.matcher(reference).matches() || !AMOUNT.matcher(amount).matches()
                || !CURRENCY.matcher(currency).matches()) {
            throw badRequest("CSV record " + record.getRecordNumber() + " has an invalid reference, amount or currency.");
        }
        try {
            return new Settlement(reference, Long.parseLong(amount), currency);
        } catch (NumberFormatException e) {
            throw badRequest("The amount in CSV record " + record.getRecordNumber() + " exceeds the 64-bit range.");
        }
    }

    private static ResponseStatusException badRequest(String detail) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, detail);
    }
}
