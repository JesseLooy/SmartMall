package org.agent.ai_service.evaluation;

import org.agent.ai_service.entity.IntentType;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class IntentDatasetReader {
    private IntentDatasetReader() {
    }

    public static List<IntentSample> read(byte[] bytes) {
        String[] lines = new String(bytes, StandardCharsets.UTF_8).split("\\R");
        if (lines.length < 2 || !"id\tinput\texpected".equals(lines[0])) {
            throw new IllegalArgumentException("Dataset must begin with id<TAB>input<TAB>expected");
        }
        List<IntentSample> samples = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (int index = 1; index < lines.length; index++) {
            if (lines[index].isBlank()) {
                continue;
            }
            String[] fields = lines[index].split("\t", -1);
            if (fields.length != 3) {
                throw new IllegalArgumentException("Expected three TSV fields on line " + (index + 1));
            }
            if (!ids.add(fields[0])) {
                throw new IllegalArgumentException("Duplicate sample id on line " + (index + 1));
            }
            samples.add(new IntentSample(fields[0], fields[1], IntentType.valueOf(fields[2])));
        }
        if (samples.isEmpty()) {
            throw new IllegalArgumentException("Evaluation dataset must not be empty");
        }
        return List.copyOf(samples);
    }
}
