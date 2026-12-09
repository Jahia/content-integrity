package org.jahia.modules.contentintegrity.api;

import java.util.Collection;

/**
 * Reads the errors of the stored results, and runs the fixes of all their errors in the background. The GraphQL API
 * and the administration screen use this service, so a fix started by any client is seen by the others.
 * <p>
 * This service checks no permission: the caller checks that the current user may read the results, and fix their errors.
 */
public interface ScanResultsService {

    /**
     * @param resultsID the identifier of the stored results. When blank, the latest results of a scan which is over
     * @param filters   the filters of the errors, as {@link ScanResultsDetails} describes them, or null
     * @return the errors of the results which match the filters, or null if no stored results have this identifier
     */
    ScanResultsDetails getScanResultsDetails(String resultsID, Collection<String> filters);

    /**
     * Starts {@link ScanResultsDetails#fixAll()} in the background, as the current user. A single fix of all the errors
     * runs at a time on given results.
     *
     * @param details the errors to fix, as returned by {@link #getScanResultsDetails}
     * @return the identifier of the execution
     * @throws FixAllRunningException if a fix of all the errors already runs on these results
     */
    String startFixAll(ScanResultsDetails details);

    /**
     * @param executionID the identifier of an execution of {@link #startFixAll}. When blank, the execution which runs on
     *                    the results is returned
     * @param resultsID   the identifier of the results, used when no execution is given
     * @return the progress of the execution, or null if there is none
     */
    FixAllProgress getFixAllProgress(String executionID, String resultsID);

    /**
     * @return true if a fix of all the errors runs on these results
     */
    boolean isFixAllRunning(String resultsID);
}
