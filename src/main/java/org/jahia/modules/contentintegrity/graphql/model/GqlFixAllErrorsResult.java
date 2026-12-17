package org.jahia.modules.contentintegrity.graphql.model;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import org.jahia.modules.contentintegrity.api.FixAllOutcome;

import java.util.List;
import java.util.stream.Collectors;

@GraphQLDescription("The outcome of the fix of all the errors matching some filters")
public class GqlFixAllErrorsResult {

    private final FixAllOutcome outcome;

    public GqlFixAllErrorsResult(FixAllOutcome outcome) {
        this.outcome = outcome;
    }

    @GraphQLField
    @GraphQLDescription("Number of errors fixed")
    public int getFixed() {
        return outcome.getFixed();
    }

    @GraphQLField
    @GraphQLDescription("Number of errors whose fix has failed")
    public int getFailed() {
        return outcome.getFailed();
    }

    @GraphQLField
    @GraphQLDescription("Identifiers of the errors whose fix has failed, in the order of the results")
    public List<String> getFailedIds() {
        return outcome.getFailedIds();
    }

    @GraphQLField
    @GraphQLDescription("The errors whose fix has failed, grouped by check, error type and reason")
    public List<GqlFixFailure> getFailures() {
        return outcome.getFailures().stream().map(GqlFixFailure::new).collect(Collectors.toList());
    }

    @GraphQLField
    @GraphQLDescription("Number of errors skipped: their check provides no fix, they are fixed with values typed by an administrator, " +
            "their node is virtual, it does not exist anymore, or its fix could not be prepared")
    public int getSkipped() {
        return outcome.getSkipped();
    }

    @GraphQLField
    @GraphQLDescription("The errors skipped, counted by reason: NO_FIX, TAKES_VALUES, VIRTUAL_NODE, NODE_NOT_FOUND or UNREADABLE_TARGET")
    public List<GqlSkippedErrors> getSkippedReasons() {
        return outcome.getSkippedByReason().entrySet().stream()
                .map(e -> new GqlSkippedErrors(e.getKey().name(), e.getValue()))
                .collect(Collectors.toList());
    }

    @GraphQLField
    @GraphQLDescription("Number of errors which were already fixed")
    public int getAlreadyFixed() {
        return outcome.getAlreadyFixed();
    }

    @GraphQLDescription("Errors skipped for the same reason")
    public static class GqlSkippedErrors {
        private final String reason;
        private final int count;

        GqlSkippedErrors(String reason, int count) {
            this.reason = reason;
            this.count = count;
        }

        @GraphQLField
        @GraphQLDescription("NO_FIX: the check provides no fix for the error. TAKES_VALUES: the error is fixed with values typed by an administrator. " +
                "VIRTUAL_NODE: the node is served by an external provider. NODE_NOT_FOUND: the node does not exist anymore, for example removed by " +
                "another fix. UNREADABLE_TARGET: the node to fix, or its translation, could not be read to prepare the fix")
        public String getReason() {
            return reason;
        }

        @GraphQLField
        public int getCount() {
            return count;
        }
    }

    @GraphQLDescription("Errors of the same type whose fix has failed for the same reason")
    public static class GqlFixFailure {
        private final FixAllOutcome.Failure failure;

        GqlFixFailure(FixAllOutcome.Failure failure) {
            this.failure = failure;
        }

        @GraphQLField
        public String getCheckName() {
            return failure.getCheckName();
        }

        @GraphQLField
        public String getErrorType() {
            return failure.getErrorType();
        }

        @GraphQLField
        @GraphQLDescription("The message of the exception raised by the fix, null when the fix has run without fixing the error")
        public String getMessage() {
            return failure.getMessage();
        }

        @GraphQLField
        public int getCount() {
            return failure.getCount();
        }
    }
}
