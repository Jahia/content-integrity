package org.jahia.modules.contentintegrity.jcrcommands;

import org.apache.karaf.shell.api.action.Action;
import org.apache.karaf.shell.api.action.Command;
import org.apache.karaf.shell.api.action.Completion;
import org.apache.karaf.shell.api.action.Option;
import org.apache.karaf.shell.api.action.lifecycle.Reference;
import org.apache.karaf.shell.api.action.lifecycle.Service;
import org.jahia.modules.contentintegrity.api.ContentIntegrityService;
import org.jahia.modules.contentintegrity.jcrcommands.completers.OutputLevelCompleter;

@Command(scope = "jcr", name = "integrity-printChecks", description = "Prints out the registered checks")
@Service
public class PrintRegisteredChecksCommand extends JCRCommandSupport implements Action {

    @Reference
    private ContentIntegrityService integrityService;

    // -l is kept for the scripts which use it, but means --limit in the other commands
    @Option(name = "-o", aliases = {"--outputLevel", "-l"}, description = "Output level. -l is deprecated: use -o")
    @Completion(OutputLevelCompleter.class)
    private String listChecks;

    @Override
    public Object execute() throws Exception {
        final boolean fullOutput = "full".equalsIgnoreCase(listChecks);
        for (String s : integrityService.printIntegrityChecksList(!fullOutput)) {
            System.out.println(s);
        }
        return null;
    }
}
