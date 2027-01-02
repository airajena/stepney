package io.github.airajena.stepney.permit.etcd;

import io.github.airajena.stepney.permit.Cover;
import io.github.airajena.stepney.permit.Money;
import io.github.airajena.stepney.permit.Phase;
import io.github.airajena.stepney.permit.SharedRecord;
import java.time.Instant;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** The record as text. Anything that is missing or unknown is an error, and never a default value. */
final class RecordJson {

    private static final JsonMapper JSON = new JsonMapper();

    private RecordJson() {}

    static String write(SharedRecord record, String reason, String by) {
        return node(record, reason, by).toString();
    }

    static String writeHistory(SharedRecord record, String reason, String by, Instant at) {
        return node(record, reason, by).put("at", at.toString()).toString();
    }

    static SharedRecord read(String json) {
        try {
            JsonNode node = JSON.readTree(json);
            return new SharedRecord(
                    Phase.valueOf(text(node, "phase")),
                    whole(node, "term"),
                    Cover.valueOf(text(node, "cover")),
                    Money.ofPaise(whole(node, "ceilingPaise")));
        } catch (JacksonException | IllegalArgumentException e) {
            throw new RecordUnavailableException("the record makes no sense: " + json, e);
        }
    }

    private static ObjectNode node(SharedRecord record, String reason, String by) {
        return JSON.createObjectNode()
                .put("phase", record.phase().name())
                .put("term", record.term())
                .put("cover", record.cover().name())
                .put("ceilingPaise", record.ceiling().paise())
                .put("reason", reason)
                .put("by", by);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isString()) {
            throw new IllegalArgumentException(field + " is not a text");
        }
        return value.stringValue();
    }

    private static long whole(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || !value.isIntegralNumber() || !value.canConvertToLong()) {
            throw new IllegalArgumentException(field + " is not a whole number");
        }
        return value.longValue();
    }
}
