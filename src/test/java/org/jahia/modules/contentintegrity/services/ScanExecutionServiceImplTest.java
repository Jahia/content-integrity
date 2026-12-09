package org.jahia.modules.contentintegrity.services;

import org.jahia.modules.contentintegrity.api.ConcurrentExecutionException;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.ScanExecution;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

public class ScanExecutionServiceImplTest {

    private static final List<String> EDIT = Collections.singletonList("default");

    private ScanExecutionServiceImpl executionService;

    @Before
    public void setUp() throws Exception {
        executionService = new ScanExecutionServiceImpl();
        // Another scan runs: the service refuses a second one before it reads the JCR
        final ContentIntegrityService service = (ContentIntegrityService) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class[]{ContentIntegrityService.class}, (proxy, method, args) -> {
                    if ("isScanRunning".equals(method.getName())) return Boolean.TRUE;
                    throw new UnsupportedOperationException(method.getName());
                });
        final Field field = ScanExecutionServiceImpl.class.getDeclaredField("service");
        field.setAccessible(true);
        field.set(executionService, service);
    }

    @Test
    public void knowsNoExecutionBeforeTheFirstScan() {
        assertNull(executionService.getLatestExecutionID());
        assertNull(executionService.getExecution("unknown"));
        assertNull(executionService.getExecution(null));
        assertFalse(executionService.stopScan("unknown"));
    }

    @Test
    public void finishesAtOnceAScanWithNoCheck() {
        final String id = executionService.startScan(EDIT, null, null, false, Collections.emptyList());
        final ScanExecution execution = executionService.getExecution(id);
        assertEquals(ScanExecution.Status.FINISHED, execution.getStatus());
        assertEquals(Collections.singletonList(ScanExecutionServiceImpl.NO_CHECK_SELECTED), execution.getLogs());
        assertNull("No results are stored", execution.getResultsID());
        assertFalse("A finished scan can't be stopped", executionService.stopScan(id));
    }

    @Test
    public void failsAScanStartedWhileAnotherOneRuns() {
        final String id = executionService.startScan(EDIT, "/sites", null, false, Collections.singletonList("someCheck"));
        final ScanExecution execution = executionService.getExecution(id);
        assertEquals(ScanExecution.Status.FAILED, execution.getStatus());
        assertEquals(Collections.singletonList(new ConcurrentExecutionException().getMessage()), execution.getLogs());
        assertEquals(id, executionService.getLatestExecutionID());
    }

    @Test(expected = IllegalArgumentException.class)
    public void refusesAScanWithNoWorkspace() {
        executionService.startScan(Collections.emptyList(), null, null, false, Collections.singletonList("someCheck"));
    }
}
