package org.jahia.modules.contentintegrity.graphql.model;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;
import org.jahia.modules.contentintegrity.api.FixAllProgress;

// The state of a fix of all the errors at a given time: an event of its subscription, or the answer of its query
@GraphQLDescription("The progress of a fix of all the errors matching filters, run in the background")
public class GqlFixAllProgress {

    private static final String UNKNOWN_EXECUTION = "Unknown execution ID";

    private final String id, status, resultsID, error;
    private final int total, processed, fixed, failed, skipped;
    private final GqlFixAllErrorsResult result;
    private final boolean running;

    GqlFixAllProgress(FixAllProgress progress) {
        id = progress.getID();
        status = progress.getStatus().getDescription();
        resultsID = progress.getResultsID();
        total = progress.getTotal();
        processed = progress.getProcessed();
        fixed = progress.getFixed();
        failed = progress.getFailed();
        skipped = progress.getSkipped();
        result = progress.getOutcome() == null ? null : new GqlFixAllErrorsResult(progress.getOutcome());
        error = progress.getFailure();
        running = progress.isRunning();
    }

    private GqlFixAllProgress(String id) {
        this.id = id;
        status = UNKNOWN_EXECUTION;
        resultsID = null;
        total = processed = fixed = failed = skipped = 0;
        result = null;
        error = null;
        running = false;
    }

    static GqlFixAllProgress unknown(String executionID) {
        return new GqlFixAllProgress(executionID);
    }

    boolean isRunning() {
        return running;
    }

    @GraphQLField
    @GraphQLName("id")
    public String getID() {
        return id;
    }

    @GraphQLField
    @GraphQLDescription("running, finished or failed")
    public String getStatus() {
        return status;
    }

    @GraphQLField
    @GraphQLName("resultsID")
    @GraphQLDescription("The ID of the results whose errors are fixed")
    public String getResultsIdentifier() {
        return resultsID;
    }

    @GraphQLField
    @GraphQLDescription("Number of errors matching the filters, when the fix was started")
    public int getTotal() {
        return total;
    }

    @GraphQLField
    @GraphQLDescription("Number of errors processed so far: fixed, not fixed or skipped")
    public int getProcessed() {
        return processed;
    }

    @GraphQLField
    @GraphQLDescription("Number of errors fixed so far")
    public int getFixed() {
        return fixed;
    }

    @GraphQLField
    @GraphQLDescription("Number of errors whose fix has failed so far")
    public int getFailed() {
        return failed;
    }

    @GraphQLField
    @GraphQLDescription("Number of errors skipped so far, the ones already fixed included")
    public int getSkipped() {
        return skipped;
    }

    @GraphQLField
    @GraphQLDescription("The outcome of the fix, as returned by fixAllErrors, once it is finished")
    public GqlFixAllErrorsResult getResult() {
        return result;
    }

    @GraphQLField
    @GraphQLDescription("Why the fix has failed, when its status is failed")
    public String getError() {
        return error;
    }
}
