package org.jahia.modules.contentintegrity.graphql.model;

import graphql.annotations.annotationTypes.GraphQLDescription;
import graphql.annotations.annotationTypes.GraphQLField;
import graphql.annotations.annotationTypes.GraphQLName;

// The state of a fix of all the errors at a given time: an event of its subscription, or the answer of its query
@GraphQLDescription("The progress of a fix of all the errors matching filters, run in the background")
public class GqlFixAllProgress {

    private final String id, status, resultsID, error;
    private final int total, processed, fixed, failed, skipped;
    private final GqlFixAllErrorsResult result;

    GqlFixAllProgress(String id, String status, String resultsID, int total, int processed, int fixed, int failed, int skipped,
                      GqlFixAllErrorsResult result, String error) {
        this.id = id;
        this.status = status;
        this.resultsID = resultsID;
        this.total = total;
        this.processed = processed;
        this.fixed = fixed;
        this.failed = failed;
        this.skipped = skipped;
        this.result = result;
        this.error = error;
    }

    boolean isRunning() {
        return GqlFixAllExecution.Status.RUNNING.getDescription().equals(status);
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
