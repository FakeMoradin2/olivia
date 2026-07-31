package com.chong.expedientes.application.organize;

import com.chong.expedientes.domain.model.CreatePdfOperation;
import com.chong.expedientes.domain.model.OrganizationPlan;
import com.chong.expedientes.domain.model.SourcePageRef;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parser mínimo del JSON de plan que genera la IA local.
 */
public class PlanJsonParser {

    private static final Pattern SUMMARY = Pattern.compile(
            "\"summary\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern OPERATION_BLOCK = Pattern.compile(
            "\\{(?:[^{}]|\\{[^{}]*\\})*\"outputFileName\"(?:[^{}]|\\{[^{}]*\\})*\\}",
            Pattern.CASE_INSENSITIVE | Pattern.DOTALL
    );
    private static final Pattern OUTPUT_NAME = Pattern.compile(
            "\"outputFileName\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern REASON = Pattern.compile(
            "\"reason\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"", Pattern.CASE_INSENSITIVE
    );
    private static final Pattern PAGE_REF = Pattern.compile(
            "\"documentId\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"\\s*,\\s*\"pageNumber\"\\s*:\\s*(\\d+)"
                    + "|\"pageNumber\"\\s*:\\s*(\\d+)\\s*,\\s*\"documentId\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"",
            Pattern.CASE_INSENSITIVE
    );

    public Optional<OrganizationPlan> parse(String instruction, String json, String generatedBy) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }

        String summary = unescape(firstGroup(SUMMARY, json).orElse("Plan generado por IA"));
        List<CreatePdfOperation> operations = new ArrayList<>();

        Matcher opMatcher = OPERATION_BLOCK.matcher(json);
        while (opMatcher.find()) {
            String block = opMatcher.group();
            Optional<String> name = firstGroup(OUTPUT_NAME, block).map(this::unescape);
            if (name.isEmpty()) {
                continue;
            }
            String reason = unescape(firstGroup(REASON, block).orElse(""));
            List<SourcePageRef> pages = parsePages(block);
            if (pages.isEmpty()) {
                continue;
            }
            operations.add(new CreatePdfOperation(name.get(), pages, reason));
        }

        if (operations.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(new OrganizationPlan(instruction, summary, generatedBy, operations));
    }

    private List<SourcePageRef> parsePages(String block) {
        List<SourcePageRef> pages = new ArrayList<>();
        Matcher matcher = PAGE_REF.matcher(block);
        while (matcher.find()) {
            String documentId;
            int pageNumber;
            if (matcher.group(1) != null) {
                documentId = unescape(matcher.group(1));
                pageNumber = Integer.parseInt(matcher.group(2));
            } else {
                pageNumber = Integer.parseInt(matcher.group(3));
                documentId = unescape(matcher.group(4));
            }
            pages.add(new SourcePageRef(documentId, pageNumber));
        }
        return pages;
    }

    private Optional<String> firstGroup(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        if (matcher.find()) {
            return Optional.of(matcher.group(1));
        }
        return Optional.empty();
    }

    private String unescape(String value) {
        return value
                .replace("\\n", "\n")
                .replace("\\t", "\t")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }
}
