package org.jahia.modules.contentintegrity.services.checks;

import org.apache.commons.lang.StringUtils;
import org.jahia.modules.contentintegrity.api.AbstractContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.Constants;
import org.jahia.modules.contentintegrity.api.ContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorList;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.api.JCRUtils;
import org.jahia.modules.contentintegrity.services.util.RepairUtils;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.osgi.service.component.annotations.Component;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.PathNotFoundException;
import javax.jcr.RepositoryException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.jahia.modules.contentintegrity.api.Constants.LIVE_WORKSPACE;
import static org.jahia.modules.contentintegrity.api.Constants.MODULES_SUBTREE_PATH_PREFIX;
import static org.jahia.modules.contentintegrity.api.Constants.PUBLISHED;
import static org.jahia.modules.contentintegrity.api.Constants.ROOT_NODE_PATH;

@Component(service = ContentIntegrityCheck.class, immediate = true, property = {
        ContentIntegrityCheck.ExecutionCondition.APPLY_ON_NT + "=" + Constants.JAHIAMIX_LASTPUBLISHED,
        ContentIntegrityCheck.ExecutionCondition.APPLY_ON_WS + "=" + Constants.EDIT_WORKSPACE
})
public class PublicationSanityDefaultCheck extends AbstractContentIntegrityCheck implements ContentIntegrityCheck.SupportsIntegrityErrorFix {

    private static final String DIFFERENT_PATH_ROOT = "different-path-root";
    private static final String EXTRA_MSG_DIFFERENT_PATH_POTENTIAL_FP = "Warning: this node is the root of the scan, but not the root of the JCR. So the error might be a false positive, if the node is under a node which has been moved, but this move operation has not been published yet. To clarify this, you need to analyze the parent nodes, or redo the scan from a higher level";
    public static final ContentIntegrityErrorType NO_LIVE_NODE = createErrorType("NO_LIVE_NODE", "The live node with the same uuid is missing");
    public static final ContentIntegrityErrorType DIFFERENT_PATH = createErrorType("DIFFERENT_PATH", "Found a published node, with no pending modifications, but the path in live is different", true);
    public static final ContentIntegrityErrorType DIFFERENT_PATH_POTENTIAL_FP = createErrorType("DIFFERENT_PATH_POTENTIAL_FP", "Found a published node, with no pending modifications, but the path in live is different", true);
    public static final ContentIntegrityErrorType PATH_CONFLICT = createErrorType("PATH_CONFLICT", "Live node with same path but different uuid", true);
    public static final ContentIntegrityErrorType DIFFERENT_PT = createErrorType("DIFFERENT_PT", "Live node with same uuid but different primary type", true);

    /*
     * A node of another type in live, or whose live path is used by another node, needs an analysis. A node at another
     * path in live, which can't be published since it has no pending modification, is made publishable again
     */
    private static final Collection<ContentIntegrityErrorType> FIXABLE_ERRORS = Arrays.asList(NO_LIVE_NODE, DIFFERENT_PATH);

    private final Map<String, Object> inheritedErrors = new HashMap<>();
    private String scanRoot = null;

    @Override
    protected void reset() {
        inheritedErrors.clear();
        scanRoot = null;
    }

    @Override
    protected void initializeIntegrityTestInternal(JCRNodeWrapper node, Collection<String> excludedPaths) {
        scanRoot = node.getPath();
    }

    @Override
    public ContentIntegrityErrorList checkIntegrityBeforeChildren(JCRNodeWrapper node) {
        ContentIntegrityErrorList errors = null;
        try {
            final JCRSessionWrapper liveSession = JCRUtils.getSystemSession(LIVE_WORKSPACE, true);

            JCRNodeWrapper samePathLiveNode = null;
            try {
                samePathLiveNode = liveSession.getNode(node.getPath());
            } catch (PathNotFoundException ignored) {
            }
            if (samePathLiveNode != null) {
                final String samePathLiveNodeIdentifier = samePathLiveNode.getIdentifier();
                if (!StringUtils.equals(node.getIdentifier(), samePathLiveNodeIdentifier)) {
                    final String editNodeWithLiveNodeUUID = JCRUtils.runJcrCallBack(samePathLiveNodeIdentifier, id -> node.getSession().getNodeByIdentifier(id).getPath(), null, false);
                    final ContentIntegrityError error = createError(node, PATH_CONFLICT)
                            .addExtraInfo("live-node-uuid", samePathLiveNodeIdentifier, true)
                            .addExtraInfo("live-node-primary-type", samePathLiveNode.getPrimaryNodeTypeName())
                            .addExtraInfo("conflicted-edit-node", StringUtils.defaultIfBlank(editNodeWithLiveNodeUUID, "none"), true);
                    errors = trackError(errors, error);
                }
            }

            final boolean flaggedPublished = node.hasProperty(PUBLISHED) && node.getProperty(PUBLISHED).getBoolean();
            if (flaggedPublished || node.isNodeType(Constants.JMIX_AUTO_PUBLISH) || StringUtils.startsWith(node.getPath(), MODULES_SUBTREE_PATH_PREFIX)) {
                final JCRNodeWrapper liveNode;
                try {
                    liveNode = liveSession.getNodeByIdentifier(node.getIdentifier());
                } catch (ItemNotFoundException infe) {
                    final String msg = String.format("Found a node %s, but no corresponding live node exists",
                            flaggedPublished ? "flagged as published" : "auto-published");
                    final ContentIntegrityError error = createError(node, NO_LIVE_NODE, msg);
                    return trackError(errors, error);
                }

                final String liveNodePT = liveNode.getPrimaryNodeTypeName();
                if (!StringUtils.equals(node.getPrimaryNodeTypeName(), liveNodePT)) {
                    final ContentIntegrityError error = createError(node, DIFFERENT_PT)
                            .addExtraInfo("live-node-primary-type", liveNodePT);
                    errors = trackError(errors, error);
                }

                /*
                 comparison of the path between the default and live workspaces: if a node has a different path, then the test will not be done
                 on its subtree
                 */
                final String nodePath = node.getPath();
                if (!inheritedErrors.containsKey(DIFFERENT_PATH_ROOT) && !StringUtils.equals(nodePath, liveNode.getPath())) {
                    inheritedErrors.put(DIFFERENT_PATH_ROOT, nodePath);
                    // Here we check the pending modifications without considering the translation subnodes. Only a renaming of node can
                    // change its path, what should result in pending modifications on the node itself
                    if (!JCRUtils.hasPendingModifications(node)) {
                        final ContentIntegrityError error;
                        if (!StringUtils.equals(nodePath, ROOT_NODE_PATH) && StringUtils.equals(nodePath, scanRoot)) {
                            inheritedErrors.put(DIFFERENT_PATH_ROOT, nodePath);
                            error = createError(node, DIFFERENT_PATH_POTENTIAL_FP);
                            error.setExtraMsg(EXTRA_MSG_DIFFERENT_PATH_POTENTIAL_FP);
                        } else {
                            error = createError(node, DIFFERENT_PATH);
                        }
                        error.addExtraInfo("live-node-path", liveNode.getPath(), true);
                        errors = trackError(errors, error);
                    }
                }
            }
        } catch (RepositoryException e) {
            if (errors == null) errors = createEmptyErrorsList();
            errors.addError(createFrameworkError(node, e));
        }

        return errors;

        /*
        When checking if there's a node with the same ID in live, we never check if it has jmix:origin:Ws=live
        because PublicationSanityLiveCheck detects the nodes with jmix:origin:Ws=live and raises an error when there's
        a node with the same ID in default.
         */
    }

    @Override
    public ContentIntegrityErrorList checkIntegrityAfterChildren(JCRNodeWrapper node) {
        if (inheritedErrors.containsKey(DIFFERENT_PATH_ROOT) && StringUtils.equals(node.getPath(), (String) inheritedErrors.get(DIFFERENT_PATH_ROOT)))
            inheritedErrors.remove(DIFFERENT_PATH_ROOT);
        return super.checkIntegrityAfterChildren(node);
    }

    @Override
    public boolean isFixable(ContentIntegrityError error) {
        return FIXABLE_ERRORS.contains(error.getErrorType());
    }

    /*
     * NO_LIVE_NODE, from the jcr-scripts fixes: a node flagged as published but missing in live loses the flag.
     * An auto-published node missing in live is published again.
     * The error is checked again first: a node which exists in live by then is left as it is. The node may have been
     * changed since the scan, for example made auto-published by an editor, who may set j:published as well.
     * Only the node and its translations are published: a publication by main id also publishes its references and
     * its sub-nodes, such as the unpublished content of another editor referenced by the node.
     */
    @Override
    public boolean fixError(JCRNodeWrapper node, ContentIntegrityError integrityError) throws RepositoryException {
        if (integrityError.getErrorType().equals(DIFFERENT_PATH)) return markAsModified(node);
        if (!integrityError.getErrorType().equals(NO_LIVE_NODE)) return false;
        final String uuid = node.getIdentifier();
        if (JCRUtils.nodeExists(uuid, JCRUtils.getSystemSession(Constants.LIVE_WORKSPACE, true))) return true;
        // The content of the modules is published when they are deployed: like an auto-published node, it is published again
        if (node.isNodeType(Constants.JMIX_AUTO_PUBLISH) || StringUtils.startsWith(node.getPath(), MODULES_SUBTREE_PATH_PREFIX)) {
            final List<String> uuids = new ArrayList<>();
            uuids.add(uuid);
            final NodeIterator children = node.getRealNode().getNodes();
            while (children.hasNext()) {
                final Node child = children.nextNode();
                if (child.getName().startsWith(Constants.TRANSLATION_NODE_PREFIX)) uuids.add(child.getIdentifier());
            }
            RepairUtils.runWithListenersDisabled(() -> {
                if (node.hasProperty(PUBLISHED)) {
                    node.getProperty(PUBLISHED).remove();
                    node.saveSession();
                }
                RepairUtils.publishAsRoot(uuids, Constants.EDIT_WORKSPACE, Constants.LIVE_WORKSPACE);
            });
            return JCRUtils.nodeExists(uuid, JCRUtils.getSystemSession(Constants.LIVE_WORKSPACE, true));
        }
        // A node which is not flagged as published anymore is fixed
        if (!node.hasProperty(PUBLISHED)) return true;
        node.getProperty(PUBLISHED).remove();
        node.getSession().save();
        return true;
    }

    /*
     * DIFFERENT_PATH: the node was moved without being marked as modified, for example by a script, so Jahia sees nothing
     * to publish, and the live node stays at its former path. Its last modification date is set to now, at the Jackrabbit
     * level with the listeners disabled, as the fake modification that the documentation advises: the node can be
     * published again, which moves the live node to the path of the node. Nothing is published by the fix.
     * The error is checked again first: a node which is at the same path in live by then, or which has some pending
     * modifications, such as a node moved again by an editor, is left as it is.
     */
    private boolean markAsModified(JCRNodeWrapper node) throws RepositoryException {
        final JCRSessionWrapper liveSession = JCRUtils.getSystemSession(LIVE_WORKSPACE, true);
        if (!JCRUtils.nodeExists(node.getIdentifier(), liveSession)) return true;
        if (StringUtils.equals(node.getPath(), liveSession.getNodeByIdentifier(node.getIdentifier()).getPath())) return true;
        if (JCRUtils.hasPendingModifications(node)) return true;
        RepairUtils.runWithListenersDisabled(() -> {
            final Node realNode = node.getRealNode();
            realNode.setProperty(Constants.JCR_LASTMODIFIED, Calendar.getInstance());
            realNode.getSession().save();
        });
        node.getSession().refresh(false);
        return JCRUtils.hasPendingModifications(node);
    }
}
