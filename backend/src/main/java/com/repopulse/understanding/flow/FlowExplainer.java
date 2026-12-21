package com.repopulse.understanding.flow;

import com.repopulse.entity.RiskLevel;
import com.repopulse.understanding.architecture.ArchitectureDto;

import java.util.*;

public class FlowExplainer {

    public List<ArchitectureDto.ExplanationSection> explain(
            FlowDto.EndpointSummary endpoint,
            List<FlowDto.FlowStep> steps,
            List<String> warnings) {

        List<ArchitectureDto.ExplanationSection> sections = new ArrayList<>();

        // 1. Summary
        long writes = steps.stream().filter(s -> s.type() == FlowDto.StepType.DB_WRITE).count();
        long reads = steps.stream().filter(s -> s.type() == FlowDto.StepType.DB_READ).count();
        long publishes = steps.stream().filter(s -> s.type() == FlowDto.StepType.PUBLISH).count();
        long nonNoteSteps = steps.stream().filter(s -> s.type() != FlowDto.StepType.NOTE).count();

        List<String> layers = new ArrayList<>();
        for (FlowDto.FlowStep s : steps) {
            if (s.layer() != null) {
                String lower = s.layer().name().toLowerCase(Locale.ROOT);
                if (!layers.contains(lower)) {
                    layers.add(lower);
                }
            }
        }
        String layersText = layers.isEmpty() ? "none" : String.join(", ", layers);
        String verb = endpoint.httpMethod() != null ? endpoint.httpMethod() : "ANY";
        String handlerFormatted = endpoint.handler() != null ? endpoint.handler().replace('#', '.') + "()" : "handler";

        String summary = String.format(
                "A %s request to %s is handled by %s. The request passes through %d steps and touches these layers: %s. It performs %d database write(s) and %d database read(s) and publishes %d event(s).",
                verb, endpoint.path(), handlerFormatted, nonNoteSteps, layersText, writes, reads, publishes
        );
        sections.add(new ArchitectureDto.ExplanationSection("Summary", summary));

        // 2. Walkthrough
        List<String> walkthroughLines = new ArrayList<>();
        int stepNum = 0;
        for (FlowDto.FlowStep s : steps) {
            if (s.type() == FlowDto.StepType.NOTE) continue;
            stepNum++;
            String sentence = switch (s.type()) {
                case ENTRY -> String.format("A %s request to %s arrives at %s.", verb, endpoint.path(), s.to());
                case SYNC_CALL -> {
                    String base = String.format("%s calls %s.%s", s.from(), s.to(), s.label());
                    if (Boolean.TRUE.equals(s.polymorphic()) && s.implementationCount() != null) {
                        base += String.format(" (one of %d implementations)", s.implementationCount());
                    }
                    yield base + ".";
                }
                case DB_READ -> String.format("%s reads from the table '%s'.", s.from(), s.tableName());
                case DB_WRITE -> String.format("%s writes to the table '%s'.", s.from(), s.tableName());
                case DB_ACCESS -> String.format("%s accesses the table '%s'.", s.from(), s.tableName());
                case PUBLISH -> String.format("%s publishes an event to the topic '%s'.", s.from(), s.topicName());
                case CONSUME -> String.format("Separately and asynchronously, %s receives that event and runs %s.", s.to(), s.label());
                default -> "";
            };
            if (s.async() && s.type() != FlowDto.StepType.CONSUME && !sentence.isEmpty()) {
                sentence = "Asynchronously, " + Character.toLowerCase(sentence.charAt(0)) + sentence.substring(1);
            }
            walkthroughLines.add(stepNum + ". " + sentence);
        }
        if (nonNoteSteps <= 1) {
            walkthroughLines.add("No further application calls were detected from this handler.");
        }
        sections.add(new ArchitectureDto.ExplanationSection("Walkthrough", String.join(" ", walkthroughLines)));

        // 3. Asynchronous effects
        Map<String, List<String>> consumersByTopic = new LinkedHashMap<>();
        for (FlowDto.FlowStep s : steps) {
            if (s.type() == FlowDto.StepType.PUBLISH && s.topicName() != null) {
                consumersByTopic.putIfAbsent(s.topicName(), new ArrayList<>());
            } else if (s.type() == FlowDto.StepType.CONSUME && s.topicName() != null) {
                consumersByTopic.computeIfAbsent(s.topicName(), k -> new ArrayList<>()).add(s.to());
            }
        }
        if (!consumersByTopic.isEmpty()) {
            List<String> asyncSentences = new ArrayList<>();
            for (Map.Entry<String, List<String>> e : consumersByTopic.entrySet()) {
                if (e.getValue().isEmpty()) {
                    asyncSentences.add("No consumer for '" + e.getKey() + "' was found in this repository, so it may be handled by another service.");
                } else {
                    asyncSentences.add("The event on '" + e.getKey() + "' is handled by " + String.join(", ", e.getValue()) + " outside the request.");
                }
            }
            sections.add(new ArchitectureDto.ExplanationSection("Asynchronous effects", String.join(" ", asyncSentences)));
        }

        // 4. Risk
        List<String> highRiskClasses = new ArrayList<>();
        for (FlowDto.FlowStep s : steps) {
            if (s.riskLevel() == RiskLevel.HIGH && s.to() != null) {
                String item = s.to() + " (HIGH)";
                if (!highRiskClasses.contains(item)) {
                    highRiskClasses.add(item);
                }
            }
        }
        if (!highRiskClasses.isEmpty()) {
            sections.add(new ArchitectureDto.ExplanationSection(
                    "Risk",
                    "This flow passes through high-risk code: " + String.join(", ", highRiskClasses) + ". Changes here deserve extra review."
            ));
        }

        // 5. Notes
        List<String> notes = steps.stream()
                .filter(s -> s.type() == FlowDto.StepType.NOTE)
                .map(FlowDto.FlowStep::label)
                .toList();
        if (!notes.isEmpty()) {
            sections.add(new ArchitectureDto.ExplanationSection("Notes", String.join(" ", notes)));
        }

        // 6. Low resolution + Caveat
        StringBuilder caveat = new StringBuilder();
        if (warnings != null && warnings.contains("LOW_RESOLUTION")) {
            caveat.append("Many calls in this repository could not be resolved, so this flow may be incomplete. ");
        }
        caveat.append("This flow is inferred from static analysis of the source code. Dynamic behavior (reflection, conditional beans, interceptors, filters) and calls to external services are not captured.");
        sections.add(new ArchitectureDto.ExplanationSection("Caveat", caveat.toString()));

        return sections;
    }
}
