package org.jahia.modules.contentintegrity.api;

import java.util.List;

/**
 * Runs the scans in the background, one at a time, and keeps the state of their executions until the server stops. The
 * GraphQL API and the administration screen use this service, so a scan started by any client is seen by the others.
 * <p>
 * This service checks no permission: the caller checks that the current user may run a scan.
 */
public interface ScanExecutionService {

    /**
     * Starts a scan in the background, as the current user, and returns the identifier of its execution.
     * <p>
     * The execution is over at once in two cases, and its log tells why: with no check to run, it is finished; when
     * another scan runs, it has failed. Otherwise the results are stored in the JCR from the start of the scan.
     *
     * @param workspaces      the workspaces to scan, one after the other. The results of several workspaces are merged
     * @param path            the path of the node the scan starts from, the root node when null
     * @param excludedPaths   the paths of the subtrees to skip, or null
     * @param skipMountPoints true to skip the virtual nodes of the mount points
     * @param checksToRun     the identifiers of the checks to run
     * @throws IllegalArgumentException if no workspace is given
     */
    String startScan(List<String> workspaces, String path, List<String> excludedPaths, boolean skipMountPoints, List<String> checksToRun);

    /**
     * @return the state of the execution with this identifier, or null if this server has started none with it
     */
    ScanExecution getExecution(String executionID);

    /**
     * @return the identifier of the execution which runs, or else of the latest one started, or null if none was started
     */
    String getLatestExecutionID();

    /**
     * Asks the scan of this execution to stop. Its status becomes {@link ScanExecution.Status#INTERRUPTED} once the scan
     * has actually ended, so that no other scan starts in between.
     *
     * @return false if the execution does not run, or if it was already asked to stop
     */
    boolean stopScan(String executionID);
}
