package org.jahia.modules.contentintegrity.jcrcommands;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang.math.NumberUtils;
import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.Argument;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.jcrcommands.completers.ErrorIdCompleter;
import org.jahia.modules.contentintegrity.jcrcommands.completers.TestDateCompleter;
import org.jahia.modules.contentintegrity.services.ContentIntegrityResults;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

@Command(scope = "jcr", name = "integrity-fix", description = "Allows to fix an error identified by an integrity check")
@Service
public class FixIntegrityErrorsCommand extends JCRCommandSupport implements Action {

    @Reference
    private ContentIntegrityService integrityService;

    @Option(name = "-t", aliases = "--test", description = "ID of the test from which to load the error. Latest test used if not defined.")
    @Completion(TestDateCompleter.class)
    private String testID;

    @Option(name = "--confirm", description = "Confirms the fix of all the errors which are not fixed yet, with *. Without it, * prints the number of errors to fix, by check, and fixes none")
    private boolean confirm;

    @Argument(description = "ID of the error to fix. * for all, with --confirm", required = true, multiValued = true)
    @Completion(ErrorIdCompleter.class)
    private List<String> errorIDs;

    @Override
    public Object execute() throws Exception {
        if (CollectionUtils.isEmpty(errorIDs)) {
            System.out.println("No error specified");
            return null;
        }

        final ContentIntegrityResults results = loadTestResults(integrityService, testID);
        if (results == null) return null;

        final List<ContentIntegrityError> errors = results.getErrors();
        if (errorIDs.contains("*")) {
            if (errorIDs.size() > 1) System.out.println("* selects all the errors: the other IDs are ignored");
            if (!confirm) {
                printErrorsToFix(results);
                return null;
            }
            for (int i = 0; i < errors.size(); i++) {
                final ContentIntegrityError error = errors.get(i);
                if (!error.isFixed())
                    fixSingleError(error, i);
            }
        } else {
            for (String errorID : errorIDs) {
                final ContentIntegrityError error = getError(errors, errorID);
                if (error == null) continue;
                if (error.isFixed()) {
                    System.out.println(String.format("The error (id=%s) is already fixed", errorID));
                    continue;
                }
                fixSingleError(error, NumberUtils.toInt(errorID));
            }
        }
        // The fixed status is stored with the results, in the JCR
        integrityService.saveFixedErrors(results);

        return null;
    }

    /**
     * Prints the number of errors which are not fixed yet, by check, and the command which fixes them
     */
    private void printErrorsToFix(ContentIntegrityResults results) {
        final Map<String, Long> errorsByCheck = results.getErrors().stream()
                .filter(error -> !error.isFixed())
                .collect(Collectors.groupingBy(error -> StringUtils.defaultString(error.getIntegrityCheckID()), TreeMap::new, Collectors.counting()));
        if (errorsByCheck.isEmpty()) {
            System.out.println(String.format("No error to fix in the scan %s", results.getID()));
            return;
        }
        final long count = errorsByCheck.values().stream().mapToLong(Long::longValue).sum();
        System.out.println(String.format("Errors not fixed yet in the scan %s: %d", results.getID(), count));
        errorsByCheck.forEach((check, nb) -> System.out.println(String.format("    %s: %d", check, nb)));
        System.out.println(String.format("No error was fixed. To fix them all, run: jcr:integrity-fix -t %s --confirm *", results.getID()));
    }

    private void fixSingleError(ContentIntegrityError error, int errorID) {
        integrityService.fixError(error);
        if (error.isFixed()) System.out.println(String.format("Fixed the error id=%s", errorID));
        else System.out.println(String.format("Impossible to fix the error id=%s", errorID));

    }
}
