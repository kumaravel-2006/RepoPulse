package com.repopulse.understanding.flow;

import java.util.*;

public class SequenceMermaidWriter {

    public String write(List<FlowDto.FlowStep> steps) {
        if (steps.isEmpty()) {
            return "sequenceDiagram";
        }

        // Collect participants in order of first appearance (Client first, Database/Kafka when present)
        Map<String, String> participantIds = new LinkedHashMap<>();
        int idx = 0;
        for (FlowDto.FlowStep step : steps) {
            if (step.type() == FlowDto.StepType.NOTE) {
                continue;
            }
            if (!participantIds.containsKey(step.from())) {
                participantIds.put(step.from(), participantId(step.from(), idx++));
            }
            if (!participantIds.containsKey(step.to())) {
                participantIds.put(step.to(), participantId(step.to(), idx++));
            }
        }

        StringBuilder sb = new StringBuilder();
        sb.append("sequenceDiagram\n");
        for (Map.Entry<String, String> entry : participantIds.entrySet()) {
            sb.append("  participant ").append(entry.getValue())
                    .append(" as ").append(sanitizeName(entry.getKey())).append("\n");
        }

        boolean inAsyncRect = false;
        String lastParticipantId = participantIds.values().stream().findFirst().orElse("p0");

        for (FlowDto.FlowStep step : steps) {
            if (step.async() && !inAsyncRect) {
                inAsyncRect = true;
                sb.append("  rect rgb(240,240,255)\n");
                String kafkaId = participantIds.getOrDefault("Kafka", lastParticipantId);
                sb.append("    Note over ").append(kafkaId).append(": Asynchronous\n");
            } else if (!step.async() && inAsyncRect) {
                inAsyncRect = false;
                sb.append("  end\n");
            }

            String indent = inAsyncRect ? "    " : "  ";
            if (step.type() == FlowDto.StepType.NOTE) {
                sb.append(indent).append("Note over ").append(lastParticipantId)
                        .append(": ").append(sanitizeText(step.label())).append("\n");
                continue;
            }

            String fromId = participantIds.get(step.from());
            String toId = participantIds.get(step.to());
            lastParticipantId = toId;

            switch (step.type()) {
                case ENTRY, SYNC_CALL -> sb.append(indent).append(fromId).append("->>").append(toId)
                        .append(": ").append(sanitizeText(step.label())).append("\n");
                case DB_READ -> sb.append(indent).append(fromId).append("->>").append(toId)
                        .append(": SELECT ").append(sanitizeText(step.tableName())).append("\n");
                case DB_WRITE -> sb.append(indent).append(fromId).append("->>").append(toId)
                        .append(": WRITE ").append(sanitizeText(step.tableName())).append("\n");
                case DB_ACCESS -> sb.append(indent).append(fromId).append("->>").append(toId)
                        .append(": ACCESS ").append(sanitizeText(step.tableName())).append("\n");
                case PUBLISH -> sb.append(indent).append(fromId).append("-->>").append(toId)
                        .append(": publish ").append(sanitizeText(step.topicName())).append("\n");
                case CONSUME -> sb.append(indent).append(fromId).append("-->>").append(toId)
                        .append(": ").append(sanitizeText(step.label())).append(" [async]\n");
                default -> { }
            }
        }

        if (inAsyncRect) {
            sb.append("  end\n");
        }

        return sb.toString().stripTrailing();
    }

    private String participantId(String name, int index) {
        if ("Database".equals(name)) return "pDb";
        if ("Kafka".equals(name)) return "pKafka";
        return "p" + index;
    }

    private String sanitizeName(String raw) {
        if (raw == null) return "";
        return raw.replace("\"", "").replace("\r", " ").replace("\n", " ");
    }

    private String sanitizeText(String raw) {
        if (raw == null) return "";
        return raw.replace("\r", " ").replace("\n", " ");
    }
}
