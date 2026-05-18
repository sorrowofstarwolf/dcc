package com.cmb.dcc.validator;

/**
 * baseline 校验结果。
 */
public class BaselineValidationReport {
    private final boolean matched;
    private final long lineCount;
    private final long mismatchLine;
    private final String expectedLine;
    private final String actualLine;
    private final String message;

    public BaselineValidationReport(boolean matched, long lineCount, long mismatchLine,
                                    String expectedLine, String actualLine, String message) {
        this.matched = matched;
        this.lineCount = lineCount;
        this.mismatchLine = mismatchLine;
        this.expectedLine = expectedLine;
        this.actualLine = actualLine;
        this.message = message;
    }

    public static BaselineValidationReport matched(long lineCount, String message) {
        return new BaselineValidationReport(true, lineCount, -1L, "", "", message);
    }

    public static BaselineValidationReport mismatched(long lineCount, long mismatchLine,
                                                      String expectedLine, String actualLine, String message) {
        return new BaselineValidationReport(false, lineCount, mismatchLine, expectedLine, actualLine, message);
    }

    public boolean isMatched() {
        return matched;
    }

    public long getLineCount() {
        return lineCount;
    }

    public long getMismatchLine() {
        return mismatchLine;
    }

    public String getExpectedLine() {
        return expectedLine;
    }

    public String getActualLine() {
        return actualLine;
    }

    public String getMessage() {
        return message;
    }
}
