package com.lowdragmc.entitystudio.gui.editor.importer;

/**
 * One finding of the import validation pass. Codes are stable strings so tests can assert on them; the report dialog
 * lists all issues, not just the first (design doc 02 §5).
 */
public record ImportIssue(Severity severity, String code, String message) {
    public enum Severity {
        ERROR,
        WARNING,
        INFO
    }

    public static ImportIssue error(String code, String message) {
        return new ImportIssue(Severity.ERROR, code, message);
    }

    public static ImportIssue warning(String code, String message) {
        return new ImportIssue(Severity.WARNING, code, message);
    }

    public static ImportIssue info(String code, String message) {
        return new ImportIssue(Severity.INFO, code, message);
    }
}
