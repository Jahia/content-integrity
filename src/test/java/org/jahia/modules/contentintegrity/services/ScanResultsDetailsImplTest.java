package org.jahia.modules.contentintegrity.services;

import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityResults;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.api.FixAllOutcome;
import org.jahia.modules.contentintegrity.api.FixAllRunningException;
import org.jahia.modules.contentintegrity.api.FixSkipReason;
import org.jahia.modules.contentintegrity.api.ScanResultsDetails;
import org.junit.Test;

import javax.jcr.RepositoryException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ScanResultsDetailsImplTest {

    private static final String RESULTS_ID = "default_2026_12_09-10_00_00_000";

    @Test
    public void sortsTheErrorsByWorkspaceThenAsATree() {
        final ScanResultsDetails details = details(Collections.emptyList(),
                error("1", "live", "/a/b", "Check A"),
                error("2", "default", "/a/b-c", "Check A"),
                error("3", "default", "/a/b/c", "Check A"),
                error("4", "default", "/A", "Check A"),
                error("5", "default", "/a/b", "Check A"));

        assertEquals(Arrays.asList("4", "5", "3", "2", "1"), ids(details.getErrors()));
        assertEquals(5, details.getErrorCount());
        assertEquals(5, details.getTotalErrorCount());
    }

    @Test
    public void comparesThePathsNameByName() {
        assertTrue(ScanResultsDetailsImpl.comparePaths("/a/b/c", "/a/b-c") < 0);
        assertTrue(ScanResultsDetailsImpl.comparePaths("/a/B", "/a/c") < 0);
        assertTrue(ScanResultsDetailsImpl.comparePaths("/a", "/a/b") < 0);
        assertEquals(0, ScanResultsDetailsImpl.comparePaths("/a/b", "/a/b"));
    }

    @Test
    public void keepsTheErrorsWhichMatchEveryFilter() {
        final ScanResultsDetails details = details(Arrays.asList("checkName;Check A", "workspace;default", "malformed"),
                error("1", "default", "/a", "Check A"),
                error("2", "live", "/a", "Check A"),
                error("3", "default", "/b", "Check B"));

        assertEquals(Collections.singletonList("1"), ids(details.getErrors()));
        assertEquals(1, details.getErrorCount());
        assertEquals(3, details.getTotalErrorCount());
        assertNotNull(details.getError("1"));
        assertNull("An error filtered out is not returned", details.getError("2"));
    }

    @Test
    public void countsTheValuesOfAColumnWithTheFiltersOfTheOtherColumns() {
        final ScanResultsDetails details = details(Arrays.asList("checkName;Check A", "workspace;default"),
                error("1", "default", "/a", "Check A"),
                error("2", "live", "/a", "Check A"),
                error("3", "live", "/b", "Check B"));

        final Map<String, Map<String, Long>> values = details.getPossibleValues(Arrays.asList("workspace", "checkName", "workspace"), false);
        assertEquals(Arrays.asList("workspace", "checkName"), new ArrayList<>(values.keySet()));
        final Map<String, Long> workspaces = new HashMap<>();
        workspaces.put("default", 1L);
        workspaces.put("live", 1L);
        assertEquals(workspaces, values.get("workspace"));
        final Map<String, Long> checks = new HashMap<>();
        checks.put("Check A", 1L);
        checks.put("Check B", 0L);
        assertEquals(checks, values.get("checkName"));
        assertEquals(Collections.singletonMap("Check A", 1L), details.getPossibleValues(Collections.singletonList("checkName"), true).get("checkName"));
    }

    @Test
    public void returnsTheErrorsOfANodeWhateverTheFilters() {
        final ScanResultsDetails details = details(Collections.singletonList("checkName;Check B"),
                error("1", "default", "/a", "Check A"),
                error("2", "default", "/a", "Check B"),
                error("3", "live", "/a", "Check A"));

        assertEquals(Arrays.asList("1", "2"), ids(details.getNodeErrors("default", "/a")));
    }

    @Test
    public void refusesValuesWhichDoNotMatchTheIdentifiers() throws Exception {
        final ScanResultsDetails details = details(Collections.emptyList(), error("1", "default", "/a", "Check A"));
        try {
            details.fixErrors(Arrays.asList("1", "2"), Collections.singletonList(null));
            fail("The values of each error are required");
        } catch (IllegalArgumentException expected) {
            assertEquals("The values have to be given for each error, in the order of the IDs", expected.getMessage());
        }
    }

    @Test
    public void refusesAFixWhileAFixOfAllTheErrorsRuns() throws Exception {
        final ScanResultsServiceImpl resultsService = new ScanResultsServiceImpl() {
            @Override
            public boolean isFixAllRunning(String resultsID) {
                return RESULTS_ID.equals(resultsID);
            }
        };
        final ScanResultsDetails details = new ScanResultsDetailsImpl(service(), resultsService, results(error("1", "default", "/a", "Check A")), null);
        try {
            details.fixErrors(Collections.singletonList("1"), null);
            fail("A fix of all the errors runs");
        } catch (FixAllRunningException expected) {
            assertTrue(expected.getMessage().contains(RESULTS_ID));
        }
        try {
            details.fixAll();
            fail("A fix of all the errors runs");
        } catch (FixAllRunningException expected) {
            assertTrue(expected.getMessage().contains(RESULTS_ID));
        }
    }

    @Test
    public void returnsNoErrorForAnUnknownIdentifier() throws Exception {
        final ScanResultsDetails details = details(Collections.emptyList(), error("1", "default", "/a", "Check A"));
        assertNull(details.fixError("unknown", null));
    }

    @Test
    public void skipsAnErrorWhoseFixValuesCannotBeRead() {
        final AtomicInteger saves = new AtomicInteger();
        final ContentIntegrityService service = (ContentIntegrityService) Proxy.newProxyInstance(ScanResultsDetailsImplTest.class.getClassLoader(),
                new Class[]{ContentIntegrityService.class},
                (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "isFixable":
                            return Boolean.TRUE;
                        case "getFixValuesDefinition":
                            throw new RepositoryException("The translation is not published anymore");
                        case "saveFixedErrors":
                            saves.incrementAndGet();
                            return null;
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
        final ContentIntegrityError error = error("1", "live", "/a", "Check A");
        final FixAllOutcome outcome = new ScanResultsDetailsImpl(service, new ScanResultsServiceImpl(), results(error), null).fixAll();

        assertEquals(1, outcome.getSkipped());
        assertEquals(Collections.singletonMap(FixSkipReason.UNREADABLE_TARGET, 1), outcome.getSkippedByReason());
        assertEquals(FixSkipReason.UNREADABLE_TARGET, error.getFixSkipReason());
        assertEquals("The skip reason is stored with the results", 1, saves.get());
    }

    private static ScanResultsDetails details(List<String> filters, ContentIntegrityError... errors) {
        return new ScanResultsDetailsImpl(service(), new ScanResultsServiceImpl(), results(errors), filters);
    }

    private static ContentIntegrityResults results(ContentIntegrityError... errors) {
        return new ContentIntegrityResults(0L, 0L, "default", Arrays.asList(errors), Collections.emptyList()) {
            @Override
            public String getID() {
                return RESULTS_ID;
            }
        };
    }

    private static List<String> ids(List<ContentIntegrityError> errors) {
        return errors.stream().map(ContentIntegrityError::getErrorID).collect(Collectors.toList());
    }

    // The service is not called by the reads, nor before the checks of the arguments of a fix
    private static ContentIntegrityService service() {
        return (ContentIntegrityService) Proxy.newProxyInstance(ScanResultsDetailsImplTest.class.getClassLoader(), new Class[]{ContentIntegrityService.class},
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    private static ContentIntegrityError error(String id, String workspace, String path, String checkName) {
        final Map<String, Object> values = new HashMap<>();
        values.put("getErrorID", id);
        values.put("getWorkspace", workspace);
        values.put("getPath", path);
        values.put("getIntegrityCheckName", checkName);
        values.put("isFixed", Boolean.FALSE);
        values.put("isFixFailed", Boolean.FALSE);
        return (ContentIntegrityError) Proxy.newProxyInstance(ScanResultsDetailsImplTest.class.getClassLoader(), new Class[]{ContentIntegrityError.class},
                (proxy, method, args) -> {
                    if ("toString".equals(method.getName())) return id;
                    if (method.getName().startsWith("set")) {
                        values.put("g" + method.getName().substring(1), args[0]);
                        return null;
                    }
                    return values.get(method.getName());
                });
    }
}
