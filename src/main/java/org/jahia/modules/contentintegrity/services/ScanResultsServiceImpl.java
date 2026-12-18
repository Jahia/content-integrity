package org.jahia.modules.contentintegrity.services;

import org.apache.commons.lang.StringUtils;
import org.jahia.bin.filters.jcr.JcrSessionFilter;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixAllOutcome;
import org.jahia.modules.contentintegrity.api.FixAllProgress;
import org.jahia.modules.contentintegrity.api.FixAllRunningException;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.jahia.modules.contentintegrity.api.ScanResultsService;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.usermanager.JahiaUser;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

@Component(service = ScanResultsService.class, immediate = true)
public class ScanResultsServiceImpl implements ScanResultsService {

    private static final Logger logger = LoggerFactory.getLogger(ScanResultsServiceImpl.class);
    private static final int KEPT_EXECUTIONS = 50;

    // The executions of the fix of all the errors, the oldest first: beyond the limit, the oldest one is forgotten once it is over
    private final Map<String, FixAllExecution> executions = Collections.synchronizedMap(new LinkedHashMap<String, FixAllExecution>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, FixAllExecution> eldest) {
            return size() > KEPT_EXECUTIONS && eldest.getValue().status != FixAllProgress.Status.RUNNING;
        }
    });

    @Reference
    private ContentIntegrityService service;

    private static final class FixAllExecution {
        private final String id = UUID.randomUUID().toString();
        private final String resultsID;
        private final int total;
        // Written by the thread of the execution only, read by the clients which follow it
        private volatile int processed, fixed, failed, skipped;
        private final AtomicReference<FixAllOutcome> outcome = new AtomicReference<>();
        private volatile String failure;
        private volatile FixAllProgress.Status status = FixAllProgress.Status.RUNNING;

        private FixAllExecution(String resultsID, int total) {
            this.resultsID = resultsID;
            this.total = total;
        }

        // Called by the thread of the execution after each error
        private void onProgress(FixAllOutcome current) {
            fixed = current.getFixed();
            failed = current.getFailed();
            skipped = current.getSkipped() + current.getAlreadyFixed();
            processed = fixed + failed + skipped;
        }

        private FixAllProgress snapshot() {
            // The status first: the outcome is set before it
            final FixAllProgress.Status currentStatus = status;
            return new FixAllProgress(id, currentStatus, resultsID, total, processed, fixed, failed, skipped,
                    currentStatus == FixAllProgress.Status.FINISHED ? outcome.get() : null, failure);
        }
    }

    @Override
    public ScanResultsDetails getScanResultsDetails(String resultsID, Collection<String> filters) {
        final ContentIntegrityResults results = service.getTestResults(resultsID);
        return results == null ? null : new ScanResultsDetailsImpl(service, this, results, filters);
    }

    @Override
    public String startFixAll(ScanResultsDetails details) {
        if (!(details instanceof ScanResultsDetailsImpl)) {
            throw new IllegalArgumentException("The details must be the ones returned by getScanResultsDetails");
        }
        final ScanResultsDetailsImpl errors = (ScanResultsDetailsImpl) details;
        final String resultsID = errors.getResultsID();
        final FixAllExecution execution = new FixAllExecution(resultsID, errors.getErrorCount());
        synchronized (executions) {
            checkFixAllNotRunning(resultsID);
            executions.put(execution.id, execution);
        }

        final JCRSessionFactory sessionFactory = JCRSessionFactory.getInstance();
        final JahiaUser currentUser = sessionFactory.getCurrentUser();
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.execute(() -> {
            sessionFactory.setCurrentUser(currentUser);
            try {
                // The outcome is set before the status, so that a client which reads the status finds it
                execution.outcome.set(errors.fixAll(execution::onProgress));
                execution.status = FixAllProgress.Status.FINISHED;
            } catch (RuntimeException e) {
                logger.error("The fix of all the errors of the results {} failed", resultsID, e);
                execution.failure = e.getMessage();
                execution.status = FixAllProgress.Status.FAILED;
            } finally {
                JcrSessionFilter.endRequest();
            }
        });
        // The thread ends with its task
        executor.shutdown();
        return execution.id;
    }

    @Override
    public FixAllProgress getFixAllProgress(String executionID, String resultsID) {
        final FixAllExecution execution = StringUtils.isNotBlank(executionID) ? executions.get(executionID) : getRunning(resultsID);
        return execution == null ? null : execution.snapshot();
    }

    @Override
    public boolean isFixAllRunning(String resultsID) {
        return getRunning(resultsID) != null;
    }

    void checkFixAllNotRunning(String resultsID) {
        if (isFixAllRunning(resultsID)) throw new FixAllRunningException(resultsID);
    }

    private FixAllExecution getRunning(String resultsID) {
        if (StringUtils.isBlank(resultsID)) return null;
        synchronized (executions) {
            return executions.values().stream()
                    .filter(e -> e.status == FixAllProgress.Status.RUNNING && StringUtils.equals(e.resultsID, resultsID))
                    .findFirst()
                    .orElse(null);
        }
    }
}
