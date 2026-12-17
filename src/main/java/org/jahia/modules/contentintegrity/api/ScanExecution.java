package org.jahia.modules.contentintegrity.api;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The state of a scan started by {@link ScanExecutionService#startScan}, read at a given time.
 * <p>
 * The status, the start date, the identifier of the results and the reports are read when this object is created. The
 * log is read each time {@link #getLogs()} is called, so it can contain lines written after the status was read: a
 * reader which reads the status first misses no line of a scan which is over.
 */
public final class ScanExecution {

    /**
     * The status of an execution
     */
    public enum Status {
        RUNNING("running"),
        FINISHED("finished"),
        INTERRUPTED("interrupted"),
        FAILED("failed");

        private final String description;

        Status(String description) {
            this.description = description;
        }

        /**
         * @return the status in lower case, as the GraphQL API returns it
         */
        public String getDescription() {
            return description;
        }
    }

    private final String id;
    private final Status status;
    private final Instant startDate;
    private final String resultsID;
    private final List<ContentIntegrityReport> reports;
    private final List<String> log;

    /**
     * Created by the service which runs the scans.
     *
     * @param log the log of the execution, which the scan still writes while it runs. It is copied by {@link #getLogs()}
     */
    public ScanExecution(String id, Status status, Instant startDate, String resultsID, List<ContentIntegrityReport> reports, List<String> log) {
        this.id = id;
        this.status = status;
        this.startDate = startDate;
        this.resultsID = resultsID;
        this.reports = reports == null ? null : Collections.unmodifiableList(new ArrayList<>(reports));
        this.log = log;
    }

    public String getID() {
        return id;
    }

    public Status getStatus() {
        return status;
    }

    public boolean isRunning() {
        return status == Status.RUNNING;
    }

    public Instant getStartDate() {
        return startDate;
    }

    /**
     * @return the identifier of the results of the scan, which are stored from its start. Null when no scan has started,
     * for example when no check was selected, or when another scan was running
     */
    public String getResultsID() {
        return resultsID;
    }

    /**
     * @return the CSV and XLSX reports of the scan, written once it is over when it has found errors, or null
     */
    public List<ContentIntegrityReport> getReports() {
        return reports;
    }

    /**
     * @return a copy of all the lines of the log written so far
     */
    public List<String> getLogs() {
        if (log == null) return Collections.emptyList();
        // The copy of a synchronized list holds its lock
        return new ArrayList<>(log);
    }
}
