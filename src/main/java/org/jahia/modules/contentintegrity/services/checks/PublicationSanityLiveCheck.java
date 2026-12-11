package org.jahia.modules.contentintegrity.services.checks;

import org.apache.commons.collections4.CollectionUtils;
import org.apache.commons.lang.StringUtils;
import org.jahia.modules.contentintegrity.api.AbstractContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.Constants;
import org.jahia.modules.contentintegrity.api.ContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.ContentIntegrityCheckConfiguration;
import org.jahia.modules.contentintegrity.api.ContentIntegrityError;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorList;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.api.JCRUtils;
import org.jahia.modules.contentintegrity.services.util.RepairUtils;
import org.jahia.services.content.JCRContentUtils;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.nodetypes.ExtendedNodeType;
import org.osgi.service.component.annotations.Component;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.Property;
import javax.jcr.PropertyIterator;
import javax.jcr.RepositoryException;
import javax.jcr.Value;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.jahia.modules.contentintegrity.api.Constants.JAHIAMIX_LASTPUBLISHED;
import static org.jahia.modules.contentintegrity.api.Constants.JMIX_DELETED_CHILDREN;
import static org.jahia.modules.contentintegrity.api.Constants.JMIX_LIVE_PROPERTIES;
import static org.jahia.modules.contentintegrity.api.Constants.J_LIVE_PROPERTIES;
import static org.jahia.modules.contentintegrity.api.Constants.ROOT_NODE_PATH;
import static org.jahia.modules.contentintegrity.api.ContentIntegrityCheckConfiguration.BOOLEAN_PARSER;

@Component(service = ContentIntegrityCheck.class, immediate = true, property = {
        ContentIntegrityCheck.ExecutionCondition.APPLY_ON_WS + "=" + Constants.LIVE_WORKSPACE,
        ContentIntegrityCheck.ExecutionCondition.SKIP_ON_EXTERNAL_NODES + "=true"
})
public class PublicationSanityLiveCheck extends AbstractContentIntegrityCheck implements ContentIntegrityCheck.IsConfigurable, ContentIntegrityCheck.SupportsIntegrityErrorFix {

    private static final String DEEP_COMPARE_PUBLISHED_NODES = "deep-compare-published-nodes";
    private static final String REPORT_LIVE_ONLY_UNDEFINED_UGC_NODES = "report-live-only-undefined-ugc-nodes";

    private static final String LIVE_MIXINS_DECLARATION_PREFIX = "jcr:mixinTypes=";
    private static final List<String> DEFAULT_ONLY_MIXINS = Collections.singletonList(JMIX_DELETED_CHILDREN);
    /*
    Properties which can be defined on either workspace, and be missing on the other one.

    Lock related properties are ignored because they are set on a single WS (usually the default WS), and do not alter the publication status
     */
    private static final Collection<String> IGNORED_WS_ONLY_PROPS = Arrays.asList(Constants.JCR_LOCK_OWNER, Constants.J_LOCK_TYPES, Constants.J_LOCKTOKEN, Constants.JCR_LOCK_IS_DEEP, Constants.FULLPATH, Constants.NODENAME);
    /*
     */
    private static final Collection<String> IGNORED_DEFAULT_ONLY_PROPS = CollectionUtils.union(Arrays.asList(Constants.J_DELETED_CHILDREN), IGNORED_WS_ONLY_PROPS);
    /*
    J_LIVE_PROPERTIES is set on the node only in the live WS to keep track of the UGC properties
    NODENAME is sometimes missing in the default WS. Since it reflects the node name, let's ignore it
     */
    private static final Collection<String> IGNORED_LIVE_ONLY_PROPS = CollectionUtils.union(Arrays.asList(J_LIVE_PROPERTIES), IGNORED_WS_ONLY_PROPS);
    /*
    JCR_LASTMODIFIED / JCR_LASTMODIFIEDBY are not compared, because the node can be updated in live when writing UCG properties
    Versioning related properties are not compared because each workspace works with its own graph
    JCR_MIXINTYPES might differ if some mixins are added in live. Mixins are compared separately, without using this property
     */
    private static final Collection<String> NOT_COMPARED_PROPERTIES = Arrays.asList(Constants.JCR_LASTMODIFIED, Constants.JCR_LASTMODIFIEDBY,
            Constants.JCR_BASEVERSION, Constants.JCR_PREDECESSORS,
            Constants.JCR_MIXINTYPES, Constants.FULLPATH, Constants.NODENAME,
            Constants.J_LOCK_TYPES);

    public static final ContentIntegrityErrorType NO_DEFAULT_NODE = createErrorType("NO_DEFAULT_NODE", "Found not-UGC node which exists only in live", true);
    public static final ContentIntegrityErrorType MISSING_PROP_LIVE = createErrorType("MISSING_PROP_LIVE", "Missing property in live on a published node");
    public static final ContentIntegrityErrorType MISSING_PROP_DEFAULT = createErrorType("MISSING_PROP_DEFAULT", "Missing property in default on a published node");
    public static final ContentIntegrityErrorType DIFFERENT_PROP_VAL = createErrorType("DIFFERENT_PROP_VAL", "Different value for a property in default and live on a published node");
    public static final ContentIntegrityErrorType DIFFERENT_MIXINS = createErrorType("DIFFERENT_MIXINS", "Different mixins on a published node");
    public static final ContentIntegrityErrorType INCONSISTENT_UGC = createErrorType("INCONSISTENT_UGC", "Missing jmix:originWS property");
    public static final ContentIntegrityErrorType UNEXPECTED_UGC = createErrorType("UNEXPECTED_UGC", "Node flagged as UGC, while it exists in the default workspace");

    // The differences between a published node and its live node need an analysis: they are not fixed
    private static final Collection<ContentIntegrityErrorType> FIXABLE_ERRORS = Arrays.asList(NO_DEFAULT_NODE, INCONSISTENT_UGC, UNEXPECTED_UGC);

    private final ContentIntegrityCheckConfiguration configurations;

    public PublicationSanityLiveCheck() {
        configurations = new ContentIntegrityCheckConfiguration();
        configurations.declareDefaultParameter(DEEP_COMPARE_PUBLISHED_NODES, false, BOOLEAN_PARSER, "If true, the value of every property will be compared between default and live on the nodes without pending modification");
        configurations.declareDefaultParameter(REPORT_LIVE_ONLY_UNDEFINED_UGC_NODES, false, BOOLEAN_PARSER, "If true, the nodes which exist only in live, and for which we don't track if they are UGC nodes, will be reported as errors. Most of those errors should be considered as false positives.");
        // TODO: for multi-value properties, compare the order of the values
    }

    @Override
    public ContentIntegrityCheckConfiguration getConfigurations() {
        return configurations;
    }

    private boolean isDeepComparePublishedNodes() {
        return (boolean) configurations.getParameter(DEEP_COMPARE_PUBLISHED_NODES);
    }

    private boolean isReportLiveOnlyUndefinedUgcNodes() {
        return (boolean) configurations.getParameter(REPORT_LIVE_ONLY_UNDEFINED_UGC_NODES);
    }

    @Override
    public ContentIntegrityErrorList checkIntegrityBeforeChildren(JCRNodeWrapper node) {
        try {
            final JCRSessionWrapper defaultSession = JCRUtils.getSystemSession(Constants.EDIT_WORKSPACE, true);
            final JCRUtils.UGC_STATE ugcState = JCRUtils.isUGCNode(node);
            if (ugcState == JCRUtils.UGC_STATE.UGC) {
                // A node created in live has no counterpart in default: a node which exists in both is not UGC
                if (JCRUtils.nodeExists(node.getIdentifier(), defaultSession)) {
                    return createSingleError(createError(node, UNEXPECTED_UGC));
                }
                return null;
            }
            if (ugcState == JCRUtils.UGC_STATE.INCONSISTENT) {
                return createSingleError(createError(node, INCONSISTENT_UGC));
            }

            final JCRNodeWrapper defaultNode;
            try {
                defaultNode = defaultSession.getNodeByIdentifier(node.getIdentifier());
            } catch (ItemNotFoundException infe) {
                boolean isUGC = false;

                if (node.isNodeType(Constants.JAHIANT_TRANSLATION)) {
                    /*
                    When a node has no i18n property in default, and an i18n property is written in live,
                    the translation node is created in live, but it has no j:originWS property
                    */

                    isUGC = true;
                    final PropertyIterator properties = node.getProperties();
                    while (properties.hasNext()) {
                        /*
                        Known issue: UGC i18n properties are not tracked in j:liveProperties ,
                        neither on the translation node itself or on the parent node.
                        As a consequence, if this error is raised on a jnt:translation node, this might be a false positive
                        We should consider that the node is not UGC if we find a property which is not named jcr:* AND is not tracked in j:liveProperties
                        TODO: handle this correctly if the tracking of such property gets fixed in the product
                         */
                        final Property property = properties.nextProperty();
                        if (!StringUtils.startsWith(property.getName(), Constants.PROPERTY_DEFINITION_NAME_JCR_PREFIX)) {
                            isUGC = false;
                            break;
                        }
                    }
                } else if (ugcState == JCRUtils.UGC_STATE.UNDEFINED) {
                    /*
                       Can't determine if the node is a UGC node or not. In that case, we need to assume that it is (or take the risk to report false positives)
                       Seen with permissions under /modules. Some permissions are autocreated when the module is installed, in the live workspace
                       Seen with ACE defined in live, jnt:ace doesn't inherit from jmix:originWS
                     */
                    if (node.isNodeType(Constants.JAHIANT_PERMISSION) && StringUtils.startsWith(node.getPath(), Constants.MODULES_TREE_PATH)) {
                        /*
                           It seems that some permissions are autocreated when the module is installed,
                           in the live workspace, but they do not have any j:originWS property
                         */
                        isUGC = true;
                    } else {
                        /*
                           Seen with ACE defined in live, jnt:ace doesn't inherit from jmix:originWS
                        */
                        isUGC = !isReportLiveOnlyUndefinedUgcNodes();
                    }
                }

                if (isUGC) return null;

                if (!node.isNodeType(JAHIAMIX_LASTPUBLISHED)) {
                    final JCRNodeWrapper publicationRoot = JCRUtils.runJcrSupplierCallBack(() -> JCRContentUtils.getParentOfType(node, JAHIAMIX_LASTPUBLISHED), null, false);
                    if (publicationRoot != null) {
                        // The node is a technical node attached to a publication compliant node  (such as access rights, references in text, ...)
                        final JCRNodeWrapper publicationRootDefault = JCRUtils.runJcrSupplierCallBack(() -> defaultSession.getNodeByIdentifier(publicationRoot.getIdentifier()), null, false);
                        if (publicationRootDefault == null) {
                            // The parent itself holds the error, reporting it again on the technical node would be too verbose
                            return null;
                        }
                        final Locale technicalNodeLocale = JCRUtils.getTechnicalNodeLocale(node);
                        final JCRNodeWrapper nodeToCheck;
                        if (technicalNodeLocale != null) {
                            nodeToCheck = JCRUtils.getI18NWrapper(publicationRootDefault, technicalNodeLocale);
                            if (nodeToCheck == null) {
                                // The technical node is related to a locale for which no translation subnode exists. That's another error for which a dedicated check should be implemented (TODO)
                                // Example: a jnt:referenceInField node, with j:fieldName=text_de and no sibling node j:translation_de
                                return null;
                            }
                        } else {
                            nodeToCheck = publicationRootDefault;
                        }
                        // The fact that the node is missing in default might be related to the pending modifications
                        if (JCRUtils.hasPendingModifications(nodeToCheck)) return null;
                    }
                }

                final ContentIntegrityError error = createError(node, NO_DEFAULT_NODE);
                return createSingleError(error);
            }
            final ContentIntegrityErrorList errors = createEmptyErrorsList();
            deepComparePublishedNodes(defaultNode, node, errors);
            return errors;
        } catch (RepositoryException e) {
            return createSingleError(createFrameworkError(node, e));
        }
    }

    private void deepComparePublishedNodes(JCRNodeWrapper defaultNode, JCRNodeWrapper liveNode, ContentIntegrityErrorList errors) {
        if (!isDeepComparePublishedNodes()) return;

        /*
        The repository root is not auto published.
        When ACL are defined on the repository root, jmix:accessControlled is added to the node in default , but not in live,
        what makes differences on the property jcr:mixinTypes
        */
        if (StringUtils.equals(defaultNode.getPath(), ROOT_NODE_PATH)) return;

        if (JCRUtils.hasPendingModifications(defaultNode, false, true)) return;

        try {
            final PropertyIterator properties = defaultNode.getRealNode().getProperties();
            while (properties.hasNext()) {
                final Property defaultProperty = properties.nextProperty();
                final String pName = defaultProperty.getName();
                if (!liveNode.getRealNode().hasProperty(pName)) {
                    if (!IGNORED_DEFAULT_ONLY_PROPS.contains(pName)) {
                        errors.addError(createError(liveNode, MISSING_PROP_LIVE)
                                .addExtraInfo("property name", pName));
                    }
                } else if (!NOT_COMPARED_PROPERTIES.contains(pName) &&
                        !JCRUtils.propertyValueEquals(defaultProperty, liveNode.getRealNode().getProperty(pName))) {
                    errors.addError(createError(liveNode, DIFFERENT_PROP_VAL)
                            .addExtraInfo("property name", pName));
                }
            }
            final PropertyIterator liveProperties = liveNode.getRealNode().getProperties();
            Set<String> ugcProperties = null;
            while (liveProperties.hasNext()) {
                final Property liveProperty = liveProperties.nextProperty();
                final String pName = liveProperty.getName();
                if (!IGNORED_LIVE_ONLY_PROPS.contains(pName) && !defaultNode.getRealNode().hasProperty(pName)) {
                    if (ugcProperties == null) {
                        ugcProperties = getUgcProperties(liveNode, errors);
                    }
                    if (ugcProperties == null || !ugcProperties.contains(pName)) {
                        /*
                        Known issue: UGC i18n properties are not tracked in j:liveProperties ,
                        neither on the translation node itself or on the parent node.
                        As a consequence, if this error is raised on a jnt:translation node, this might be a false positive
                        TODO: handle this correctly if the tracking of such property gets fixed in the product
                         */
                        errors.addError(createError(liveNode, MISSING_PROP_DEFAULT)
                                .addExtraInfo("property name", pName));
                    }
                }
            }

            compareMixins(defaultNode, liveNode, errors);

        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(liveNode, e));
        }
    }

    private Set<String> getUgcProperties(JCRNodeWrapper liveNode, ContentIntegrityErrorList errors) throws RepositoryException {
        if (!liveNode.hasProperty(J_LIVE_PROPERTIES)) return null;

        return Arrays.stream(liveNode.getProperty(J_LIVE_PROPERTIES).getValues())
                .map(v -> getStringValue(v, errors, liveNode))
                .filter(Objects::nonNull)
                .filter(v -> !StringUtils.startsWith(v, LIVE_MIXINS_DECLARATION_PREFIX))
                .collect(Collectors.toSet());
    }

    private void compareMixins(JCRNodeWrapper defaultNode, JCRNodeWrapper liveNode, ContentIntegrityErrorList errors) {
        try {
            final Set<String> defaultMixins = getNodeMixins(defaultNode, DEFAULT_ONLY_MIXINS);
            final Set<String> liveMixins = getNodeMixins(liveNode, null);
            final Collection<String> liveOnlyMixins = CollectionUtils.subtract(liveMixins, defaultMixins);
            final Collection<String> defaultOnlyMixins = CollectionUtils.subtract(defaultMixins, liveMixins);

            if (CollectionUtils.isEmpty(liveOnlyMixins)) {
                if (defaultMixins.size() == liveMixins.size()) {
                    // No mixin is only in live, and the collections have the same size, so they are equal
                    return;
                } else {
                    // In this case, there are some additional mixins in default
                    errors.addError(createError(liveNode, DIFFERENT_MIXINS)
                            .addExtraInfo("default-only-mixins", defaultOnlyMixins));
                }
                return;
            }

            Set<String> ugcMixins = null;
            if (liveNode.isNodeType(JMIX_LIVE_PROPERTIES) && liveNode.hasProperty(J_LIVE_PROPERTIES)) {
                ugcMixins = Arrays.stream(liveNode.getProperty(J_LIVE_PROPERTIES).getValues())
                        .map(v -> getStringValue(v, errors, liveNode))
                        .filter(v -> StringUtils.startsWith(v, LIVE_MIXINS_DECLARATION_PREFIX))
                        .map(v -> StringUtils.substring(v, LIVE_MIXINS_DECLARATION_PREFIX.length()))
                        .collect(Collectors.toSet());
            }
            final Set<String> finalUgcMixins = ugcMixins;
            final Set<String> filteredLiveOnlyMixins = liveOnlyMixins.stream()
                    .filter(s -> {
                        if (StringUtils.equals(s, JMIX_LIVE_PROPERTIES)) return false;
                        return finalUgcMixins == null || !finalUgcMixins.contains(s);
                    })
                    .collect(Collectors.toCollection(TreeSet::new));
            if (CollectionUtils.isNotEmpty(filteredLiveOnlyMixins) || CollectionUtils.isNotEmpty(defaultOnlyMixins)) {
                errors.addError(createError(liveNode, DIFFERENT_MIXINS)
                        .addExtraInfo("default-only-mixins", defaultOnlyMixins)
                        .addExtraInfo("live-only-mixins", filteredLiveOnlyMixins));
            }
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(liveNode, e));
        }
    }

    private String getStringValue(Value v, ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) {
        try {
            return v.getString();
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(checkedNode, e));
            return null;
        }
    }

    private Set<String> getNodeMixins(JCRNodeWrapper node, List<String> ignoredMixins) throws RepositoryException {
        return Arrays.stream(node.getMixinNodeTypes())
                .map(ExtendedNodeType::getName)
                .filter(m -> CollectionUtils.isEmpty(ignoredMixins) || !ignoredMixins.contains(m))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    @Override
    public boolean isFixable(ContentIntegrityError error) {
        return FIXABLE_ERRORS.contains(error.getErrorType());
    }

    /*
     * From the jcr-scripts fixes:
     * - NO_DEFAULT_NODE: the deletion of the node in default is considered as not published, and the node is
     *   restored in default by publishing it from live (no content is lost);
     * - INCONSISTENT_UGC: j:originWS is set, to default when the node exists in default, to live otherwise;
     * - UNEXPECTED_UGC: the node exists in default, so it is flagged as non UGC: j:originWS is set to default
     *   (from the clean-recursive script).
     */
    @Override
    public boolean fixError(JCRNodeWrapper node, ContentIntegrityError integrityError) throws RepositoryException {
        final String uuid = node.getIdentifier();
        if (integrityError.getErrorType().equals(NO_DEFAULT_NODE)) {
            // The live node is published to its path in default: another node at this path, which PublicationSanityDefaultCheck
            // reports as PATH_CONFLICT, makes the publication fail, and only an analysis tells which node to keep
            final JCRSessionWrapper defaultSession = JCRUtils.getSystemSession(Constants.EDIT_WORKSPACE, true);
            if (defaultSession.nodeExists(node.getPath()) && !StringUtils.equals(defaultSession.getNode(node.getPath()).getIdentifier(), uuid)) {
                throw new RepositoryException(String.format("The path %s is used in default by another node, %s (PATH_CONFLICT): " +
                        "rename or delete one of the two nodes, then fix the error again", node.getPath(), defaultSession.getNode(node.getPath()).getIdentifier()));
            }
            // A node whose type is undeclared would be copied as is to default, with the errors it has in live: its module
            // has to be started again, or the node deleted by the fix of UndeclaredNodeTypesCheck. The publication creates
            // the ancestors missing in default as well, such as the node of a translation node: they are checked too
            for (Node restored = node.getRealNode(); ; restored = restored.getParent()) {
                final String undeclaredType = UndeclaredNodeTypesCheck.describeUndeclaredType(restored);
                if (undeclaredType != null) {
                    // Without the path, so that the fix of all the errors counts the failures of a type together
                    throw new RepositoryException(String.format("The %s has the type %s, which is not declared, and the fix would copy it to " +
                            "default. Start the module which declares the type, or name the type in the configuration types-to-fix of " +
                            "UndeclaredNodeTypesCheck, whose fix deletes the node, then fix the errors again", restored.isSame(node.getRealNode()) ? "node" : "parent node, which the fix creates in default too,",
                            undeclaredType));
                }
                if (restored.getDepth() == 0 || JCRUtils.nodeExists(restored.getParent().getIdentifier(), defaultSession)) break;
            }
            RepairUtils.publishAsRoot(Collections.singletonList(uuid), Constants.LIVE_WORKSPACE, Constants.EDIT_WORKSPACE);
            return JCRUtils.nodeExists(uuid, JCRUtils.getSystemSession(Constants.EDIT_WORKSPACE, true));
        }
        if (integrityError.getErrorType().equals(UNEXPECTED_UGC)) {
            RepairUtils.runWithListenersDisabled(() -> {
                node.setProperty(Constants.ORIGIN_WORKSPACE, Constants.EDIT_WORKSPACE);
                node.saveSession();
            });
            return true;
        }
        if (integrityError.getErrorType().equals(INCONSISTENT_UGC)) {
            final boolean existsInDefault = JCRUtils.nodeExists(uuid, JCRUtils.getSystemSession(Constants.EDIT_WORKSPACE, true));
            RepairUtils.runWithListenersDisabled(() -> {
                node.setProperty(Constants.ORIGIN_WORKSPACE, existsInDefault ? Constants.EDIT_WORKSPACE : Constants.LIVE_WORKSPACE);
                node.saveSession();
            });
            return true;
        }
        return false;
    }
}
