package org.jahia.modules.contentintegrity.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The outcome of the fix of all the errors which match some filters: the number of errors fixed, not fixed and skipped.
 * The fix writes it from one thread, as it processes the errors.
 */
public final class FixAllOutcome {

    /**
     * Why the fix of all the errors skips an error
     */
    public enum SkipReason {
        /**
         * The check provides no fix for the error
         */
        NO_FIX,
        /**
         * The error is fixed with values typed by an administrator
         */
        TAKES_VALUES,
        /**
         * The node is served by an external provider
         */
        VIRTUAL_NODE,
        /**
         * The node does not exist anymore, for example removed by another fix
         */
        NODE_NOT_FOUND,
        /**
         * The node to fix, or its translation, could not be read to prepare the fix, which would fail the same way
         */
        UNREADABLE_TARGET
    }

    /**
     * Errors of the same type whose fix has failed for the same reason
     */
    public static final class Failure {
        private final String checkName;
        private final String errorType;
        private final String message;
        private int count;

        private Failure(String checkName, String errorType, String message) {
            this.checkName = checkName;
            this.errorType = errorType;
            this.message = message;
        }

        public String getCheckName() {
            return checkName;
        }

        public String getErrorType() {
            return errorType;
        }

        /**
         * @return the message of the exception raised by the fix, null when the fix has run without fixing the error
         */
        public String getMessage() {
            return message;
        }

        public int getCount() {
            return count;
        }
    }

    private int fixed;
    private int failed;
    private int skipped;
    private int alreadyFixed;
    private final List<String> failedIds = new ArrayList<>();
    private final Map<SkipReason, Integer> skippedByReason = new LinkedHashMap<>();
    private final Map<List<String>, Failure> failures = new LinkedHashMap<>();

    public void addFixed() {
        fixed++;
    }

    public void addFailed(ContentIntegrityError error) {
        failed++;
        failedIds.add(error.getErrorID());
        final String errorType = Optional.ofNullable(error.getErrorType()).map(ContentIntegrityErrorType::getKey).orElse(null);
        failures.computeIfAbsent(Arrays.asList(error.getIntegrityCheckName(), errorType, error.getFixFailureMessage()),
                key -> new Failure(key.get(0), key.get(1), key.get(2))).count++;
    }

    public void addSkipped(SkipReason reason) {
        skipped++;
        skippedByReason.merge(reason, 1, Integer::sum);
    }

    public void addAlreadyFixed() {
        alreadyFixed++;
    }

    public int getFixed() {
        return fixed;
    }

    public int getFailed() {
        return failed;
    }

    /**
     * @return the identifiers of the errors whose fix has failed, in the order of the results
     */
    public List<String> getFailedIds() {
        return Collections.unmodifiableList(failedIds);
    }

    /**
     * @return the errors whose fix has failed, grouped by check, error type and reason
     */
    public List<Failure> getFailures() {
        return new ArrayList<>(failures.values());
    }

    public int getSkipped() {
        return skipped;
    }

    /**
     * @return the number of errors skipped, by reason, in the order of the first error skipped for each reason
     */
    public Map<SkipReason, Integer> getSkippedByReason() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(skippedByReason));
    }

    public int getAlreadyFixed() {
        return alreadyFixed;
    }
}
