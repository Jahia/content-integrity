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
import org.jahia.modules.contentintegrity.api.FixValuesDefinition;
import org.jahia.modules.contentintegrity.api.JCRUtils;
import org.jahia.modules.contentintegrity.services.Utils;
import org.jahia.modules.contentintegrity.services.util.AclPrincipals;
import org.jahia.modules.contentintegrity.services.util.AclRoles;
import org.jahia.modules.contentintegrity.services.util.RepairUtils;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.content.JCRContentUtils;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRObservationManager;
import org.jahia.services.content.JCRPropertyWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.jahia.services.content.JCRValueWrapper;
import org.jahia.services.content.decorator.JCRGroupNode;
import org.jahia.services.content.decorator.JCRSiteNode;
import org.jahia.services.sites.JahiaSitesService;
import org.jahia.services.usermanager.JahiaGroupManagerService;
import org.jahia.services.usermanager.JahiaUserManagerService;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.Node;
import javax.jcr.PropertyIterator;
import javax.jcr.RepositoryException;
import javax.jcr.Value;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.jahia.modules.contentintegrity.api.Constants.ACE_TYPE_DENY;
import static org.jahia.modules.contentintegrity.api.Constants.ACE_TYPE_GRANT;
import static org.jahia.modules.contentintegrity.api.Constants.ACL;
import static org.jahia.modules.contentintegrity.api.Constants.EDIT_WORKSPACE;
import static org.jahia.modules.contentintegrity.api.Constants.EXTERNAL_ACE_NODENAME_PREFIX;
import static org.jahia.modules.contentintegrity.api.Constants.EXTERNAL_PERMISSIONS_PATH;
import static org.jahia.modules.contentintegrity.api.Constants.JAHIANT_ROLE;
import static org.jahia.modules.contentintegrity.api.Constants.JCR_LASTMODIFIED;
import static org.jahia.modules.contentintegrity.api.Constants.JCR_PATH_SEPARATOR;
import static org.jahia.modules.contentintegrity.api.Constants.JCR_PATH_SEPARATOR_CHAR;
import static org.jahia.modules.contentintegrity.api.Constants.JMIX_AUTO_PUBLISH;
import static org.jahia.modules.contentintegrity.api.Constants.JNT_EXTERNAL_ACE;
import static org.jahia.modules.contentintegrity.api.Constants.JNT_EXTERNAL_PERMISSIONS;
import static org.jahia.modules.contentintegrity.api.Constants.J_ACE_TYPE;
import static org.jahia.modules.contentintegrity.api.Constants.J_EXTERNAL_PERMISSIONS_NAME;
import static org.jahia.modules.contentintegrity.api.Constants.J_PRINCIPAL;
import static org.jahia.modules.contentintegrity.api.Constants.J_PRIVILEGED_ACCESS;
import static org.jahia.modules.contentintegrity.api.Constants.J_ROLES;
import static org.jahia.modules.contentintegrity.api.Constants.J_SOURCE_ACE;
import static org.jahia.modules.contentintegrity.api.Constants.LASTPUBLISHED;
import static org.jahia.modules.contentintegrity.api.Constants.LIVE_WORKSPACE;
import static org.jahia.modules.contentintegrity.api.Constants.MIX_VERSIONABLE;
import static org.jahia.modules.contentintegrity.api.Constants.PUBLISHED;
import static org.jahia.modules.contentintegrity.api.Constants.SLASH;
import static org.jahia.modules.contentintegrity.api.Constants.SPACE;
import static org.jahia.modules.contentintegrity.api.Constants.UNDERSCORE;
import static org.jahia.modules.contentintegrity.services.Utils.getSiteKey;
import static org.jahia.services.usermanager.JahiaGroupManagerService.SITE_PRIVILEGED_GROUPNAME;

@Component(service = ContentIntegrityCheck.class, immediate = true, property = {
        ContentIntegrityCheck.ExecutionCondition.APPLY_ON_NT + "=" + Constants.JAHIANT_ACE
})
public class AceSanityCheck extends AbstractContentIntegrityCheck implements
        ContentIntegrityCheck.IsConfigurable,
        ContentIntegrityCheck.SupportsIntegrityErrorFixWithValues {

    private static final Logger logger = LoggerFactory.getLogger(AceSanityCheck.class);
    private static final Pattern CURRENT_SITE_PATTERN = Pattern.compile("^currentSite");
    private static final String EXTRA_MSG_SOURCE_ACE_NOT_TYPE_GRANT = "External ACE are defined only for the ACE of type GRANT";
    private static final String EXTRA_MSG_SRC_ACE_WITHOUT_ROLES_PROP = "Impossible to check if the roles defined on the external ACE and the source ACE are consistent, since the property " + J_ROLES + " is missing on the source ACE";
    private static final String EXTRA_MSG_INVALID_PRINCIPAL = "If the principal exists, check if it is defined at site level, and if does, if this site differs from the current site. Warning: if the principal comes from an external source such as a LDAP, it might be just temporarily missing because of a connectivity issue";
    private static final String ACE_COUNT_THRESHOLD_KEY = "ace-count-threshold";
    private static final int ACE_COUNT_THRESHOLD_DEFAULT = 1000;
    private static final String JMIX_ACCESS_CONTROLLED = "jmix:accessControlled";
    private static final String J_INHERIT = "j:inherit";

    public static final ContentIntegrityErrorType NO_PRINCIPAL = createErrorType("NO_PRINCIPAL", "ACE without principal");
    public static final ContentIntegrityErrorType INVALID_PRINCIPAL = createErrorType("INVALID_PRINCIPAL", "ACE with an invalid principal");
    public static final ContentIntegrityErrorType NO_ACE_TYPE_PROP = createErrorType("NO_ACE_TYPE_PROP", "Missing property ".concat(J_ACE_TYPE));
    public static final ContentIntegrityErrorType INVALID_ACE_TYPE_PROP = createErrorType("INVALID_ACE_TYPE_PROP", "External ACE with an invalid ".concat(J_ACE_TYPE));
    public static final ContentIntegrityErrorType INVALID_NODENAME = createErrorType("INVALID_NODENAME", "ACE with an invalid nodename");
    public static final ContentIntegrityErrorType NO_SOURCE_ACE_PROP = createErrorType("NO_SOURCE_ACE_PROP", "External ACE without source ACE");
    public static final ContentIntegrityErrorType EMPTY_SOURCE_ACE_PROP = createErrorType("EMPTY_SOURCE_ACE_PROP", "External ACE without source ACE");
    public static final ContentIntegrityErrorType SOURCE_ACE_BROKEN_REF = createErrorType("SOURCE_ACE_BROKEN_REF", "Broken reference to source ACE");
    public static final ContentIntegrityErrorType INVALID_EXTERNAL_ACE_PATH = createErrorType("INVALID_EXTERNAL_ACE_PATH", "The external ACE has not the expected path");
    public static final ContentIntegrityErrorType SOURCE_ACE_NOT_TYPE_GRANT = createErrorType("SOURCE_ACE_NOT_TYPE_GRANT", "The source ACE is not of type GRANT");
    public static final ContentIntegrityErrorType INVALID_EXTERNAL_PERMISSIONS = createErrorType("INVALID_EXTERNAL_PERMISSIONS", "External ACE defined for external permissions which are not declared by the role");
    public static final ContentIntegrityErrorType MISSING_EXTERNAL_ACE = createErrorType("MISSING_EXTERNAL_ACE", "ACE with a missing external ACE");
    public static final ContentIntegrityErrorType ACE_NON_GRANT_WITH_EXTERNAL_ACE = createErrorType("ACE_NON_GRANT_WITH_EXTERNAL_ACE", "ACE of type different from GRANT with an external ACE");
    public static final ContentIntegrityErrorType DUPLICATED_REF_SRC_ACE = createErrorType("DUPLICATED_REF_SRC_ACE", "External ACE with multiple references to the same source ACE");
    public static final ContentIntegrityErrorType NO_ROLES_PROP = createErrorType("NO_ROLES_PROP", "Missing property " + J_ROLES);
    public static final ContentIntegrityErrorType INVALID_ROLES_PROP = createErrorType("INVALID_ROLES_PROP", "Invalid " + J_ROLES + " property");
    public static final ContentIntegrityErrorType ROLES_DIFFER_ON_SOURCE_ACE = createErrorType("ROLES_DIFFER_ON_SOURCE_ACE", "Roles differ between the external ACE and the source ACE");
    public static final ContentIntegrityErrorType ROLE_DOESNT_EXIST = createErrorType("ROLE_DOESNT_EXIST", "Reference to a role which does not exist");
    public static final ContentIntegrityErrorType MISSING_SITE_PRIVILEGED_GRP_MEMBER = createErrorType("MISSING_SITE_PRIVILEGED_GRP_MEMBER", "Missing member in the site privileged group");
    public static final ContentIntegrityErrorType TOO_MANY_ACE = createErrorType("TOO_MANY_ACE", "Too many ACE nodes");
    public static final ContentIntegrityErrorType ACE_OUTSIDE_ACL = createErrorType("ACE_OUTSIDE_ACL", "ACE outside of an ACL");

    // The other errors of the ACL need an analysis, such as a role which does not exist: they are not fixed
    private static final Collection<ContentIntegrityErrorType> FIXABLE_ERRORS = Arrays.asList(
            NO_PRINCIPAL, INVALID_PRINCIPAL, NO_ACE_TYPE_PROP, INVALID_ACE_TYPE_PROP,
            NO_SOURCE_ACE_PROP, EMPTY_SOURCE_ACE_PROP, SOURCE_ACE_BROKEN_REF, INVALID_EXTERNAL_ACE_PATH,
            SOURCE_ACE_NOT_TYPE_GRANT, MISSING_EXTERNAL_ACE, ROLES_DIFFER_ON_SOURCE_ACE,
            NO_ROLES_PROP, INVALID_NODENAME, INVALID_ROLES_PROP, ROLE_DOESNT_EXIST,
            DUPLICATED_REF_SRC_ACE, MISSING_SITE_PRIVILEGED_GRP_MEMBER);

    private final ContentIntegrityCheckConfiguration configurations;
    private final Map<String, Role> roles = new HashMap<>();
    private final Set<String> privilegedAccessRoles = new HashSet<>();
    private final Map<String, Long> aceBySite = new HashMap<>();
    private JahiaGroupManagerService groupService;
    private JahiaUserManagerService userService;

    public AceSanityCheck() {
        configurations = new ContentIntegrityCheckConfiguration();
        getConfigurations().declareDefaultParameter(ACE_COUNT_THRESHOLD_KEY, ACE_COUNT_THRESHOLD_DEFAULT, ContentIntegrityCheckConfiguration.INTEGER_PARSER, "Number of ACE nodes for a single site beyond which an error is raised");
    }

    @Override
    public ContentIntegrityCheckConfiguration getConfigurations() {
        return configurations;
    }

    private int getAceCountThreshold() {
        return (int) getConfigurations().getParameter(ACE_COUNT_THRESHOLD_KEY);
    }

    @Override
    protected void reset() {
        roles.clear();
        privilegedAccessRoles.clear();
        aceBySite.clear();
    }

    @Override
    public void initializeIntegrityTestInternal(JCRNodeWrapper node, Collection<String> excludedPaths) {
        if (!loadRoles()) setScanDurationDisabled(true);
        if (groupService == null) groupService = BundleUtils.getOsgiService(JahiaGroupManagerService.class, null);
        if (userService == null) userService = BundleUtils.getOsgiService(JahiaUserManagerService.class, null);
    }

    private boolean loadRoles() {
        final JCRSessionWrapper defaultSession = JCRUtils.getSystemSession(EDIT_WORKSPACE, false);
        try {
            processRole(defaultSession.getNode("/roles"), null, true);
        } catch (RepositoryException e) {
            logger.error("Error while loading the available roles", e);
            return false;
        }
        roles.values().stream().filter(Role::isPrivileged).map(Role::getName).forEach(privilegedAccessRoles::add);
        return true;
    }

    @Override
    protected ContentIntegrityErrorList finalizeIntegrityTestInternal(JCRNodeWrapper scanRootNode, Collection<String> excludedPaths) {
        return aceBySite.entrySet().stream()
                .filter(e -> e.getValue() >= getAceCountThreshold())
                .map(e -> {
                    final JCRNodeWrapper node = Optional.ofNullable(e.getKey())
                            .map(siteKey -> JCRUtils.runJcrSupplierCallBack((JCRUtils.JcrSupplierCallBack<JCRNodeWrapper>) () -> BundleUtils.getOsgiService(JahiaSitesService.class, null).getSiteByKey(siteKey, scanRootNode.getSession())))
                            .orElse(JCRUtils.runJcrSupplierCallBack(() -> scanRootNode.getSession().getNode("/")));
                    return createError(node, TOO_MANY_ACE)
                            .addExtraInfo("ace-count", e.getValue(), true)
                            .addExtraInfo("ace-count-range", Utils.getApproximateCount(e.getValue(), getAceCountThreshold()));
                })
                .collect(this::createEmptyErrorsList, ContentIntegrityErrorList::addError, Utils::mergeErrorLists);
    }

    private void processRole(JCRNodeWrapper roleNode, String parentRole, boolean isRootFolder) throws RepositoryException {
        if (!isRootFolder) {
            final Role role = new Role(roleNode);
            if (parentRole != null) {
                roles.get(parentRole).getExternalPermissions().forEach(role::addExternalPermission);
            }
            for (JCRNodeWrapper extPerm : JCRContentUtils.getNodes(roleNode, JNT_EXTERNAL_PERMISSIONS)) {
                if (!extPerm.hasProperty(EXTERNAL_PERMISSIONS_PATH)) {
                    logger.error(String.format("Skipping the external permission %s since it is invalid (no %s property)", extPerm.getPath(), EXTERNAL_PERMISSIONS_PATH));
                    continue;
                }
                role.addExternalPermission(extPerm.getName(), extPerm.getPropertyAsString(EXTERNAL_PERMISSIONS_PATH));
            }
            roles.put(role.getName(), role);
        }
        for (JCRNodeWrapper jcrNodeWrapper : JCRContentUtils.getChildrenOfType(roleNode, JAHIANT_ROLE)) {
            processRole(jcrNodeWrapper, isRootFolder ? null : roleNode.getName(), false);
        }
    }

    @Override
    public ContentIntegrityErrorList checkIntegrityBeforeChildren(JCRNodeWrapper node) {
        final ContentIntegrityErrorList errors = createEmptyErrorsList();
        try {
            // An ACE outside of an ACL grants nothing, and the fixes, which act on its ACL and on the node it secures,
            // would act on other nodes: it is only reported
            if (!Utils.isInAcl(node)) {
                errors.addError(createError(node, ACE_OUTSIDE_ACL)
                        .addExtraInfo("parent-type", node.getParent().getPrimaryNodeTypeName()));
                return errors;
            }
            final boolean isExternalAce = node.isNodeType(JNT_EXTERNAL_ACE);
            checkPrincipalOnAce(node, errors);
            checkAceNodeName(node, isExternalAce, errors);
            checkRolesProp(node, isExternalAce, errors);

            if (isExternalAce) {
                checkExternalAce(node, errors);
            } else {
                checkRegularAce(node, errors);
            }
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(node, e));
        }

        final String siteKey = getSiteKey(node.getPath());
        aceBySite.put(siteKey, Optional.ofNullable(aceBySite.get(siteKey)).map(count -> count + 1).orElse(1L));

        return errors;
    }

    private void checkExternalAce(JCRNodeWrapper externalAceNode, ContentIntegrityErrorList errors) throws RepositoryException {
        final String aceType;
        if (!externalAceNode.hasProperty(J_ACE_TYPE)) {
            errors.addError(createError(externalAceNode, NO_ACE_TYPE_PROP, "External ACE without property ".concat(J_ACE_TYPE)));
        } else if (!StringUtils.equals(ACE_TYPE_GRANT, aceType = externalAceNode.getPropertyAsString(J_ACE_TYPE))) {
            errors.addError(createError(externalAceNode, INVALID_ACE_TYPE_PROP)
                    .addExtraInfo("defined-ace-type", aceType));
        }

        boolean hasPropSourceAce = true;
        if (!externalAceNode.hasProperty(J_SOURCE_ACE)) {
            hasPropSourceAce = false;
            errors.addError(createError(externalAceNode, NO_SOURCE_ACE_PROP));
        }

        if (hasPropSourceAce) {
            final JCRValueWrapper[] values = externalAceNode.getProperty(J_SOURCE_ACE).getValues();
            if (values.length == 0) {
                errors.addError(createError(externalAceNode, EMPTY_SOURCE_ACE_PROP));
            }
            final List<String> srcAceUuids = new ArrayList<>();
            for (JCRValueWrapper value : values) {
                JCRNodeWrapper srcAce = null;
                try {
                    srcAce = value.getNode();
                } catch (RepositoryException ignored) {
                }
                if (srcAce == null) {
                    boolean isFalsePositive = false;
                    if (JCRUtils.isInLiveWorkspace(externalAceNode)) {
                        final JCRSessionWrapper defaultSession = JCRUtils.getSystemSession(EDIT_WORKSPACE, true);
                        if (JCRUtils.nodeExists(value.getString(), defaultSession)) isFalsePositive = true;
                    }
                    if (!isFalsePositive)
                        errors.addError(createError(externalAceNode, SOURCE_ACE_BROKEN_REF));
                    continue;
                }

                final String srcAceType;
                final String srcAceIdentifier = srcAce.getIdentifier();
                srcAceUuids.add(srcAceIdentifier);
                if (srcAce.hasProperty(J_ACE_TYPE) && !StringUtils.equals(ACE_TYPE_GRANT, srcAceType = srcAce.getPropertyAsString(J_ACE_TYPE))) {
                    errors.addError(createError(externalAceNode, SOURCE_ACE_NOT_TYPE_GRANT)
                            .addExtraInfo("src-ace-uuid", srcAceIdentifier, true)
                            .addExtraInfo("src-ace-path", srcAce.getPath(), true)
                            .addExtraInfo("src-ace-type", srcAceType)
                            .setExtraMsg(EXTRA_MSG_SOURCE_ACE_NOT_TYPE_GRANT));
                }

                if (externalAceNode.hasProperty(J_ROLES)) {
                    if (!srcAce.hasProperty(J_ROLES)) {
                        errors.addError(createError(externalAceNode, ROLES_DIFFER_ON_SOURCE_ACE, String.format("Missing %s property on the source ACE", J_ROLES))
                                .addExtraInfo("src-ace-uuid", srcAceIdentifier, true)
                                .addExtraInfo("src-ace-path", srcAce.getPath(), true)
                                .setExtraMsg(EXTRA_MSG_SRC_ACE_WITHOUT_ROLES_PROP));
                    } else {
                        final List<String> externalAceRoles = getRoleNames(externalAceNode, errors, externalAceNode);
                        if (CollectionUtils.isEmpty(externalAceRoles)) {
                            errors.addError(createError(externalAceNode, INVALID_ROLES_PROP, String.format("The property %s has no value", J_ROLES)));
                        } else if (externalAceRoles.size() > 1) {
                            errors.addError(createError(externalAceNode, INVALID_ROLES_PROP, String.format("Unexpected number of roles in the property %s", J_ROLES))
                                    .addExtraInfo(J_ROLES, externalAceRoles));
                        } else {
                            final List<String> srcAceRoles = getRoleNames(srcAce, errors, externalAceNode);
                            final String role = externalAceRoles.get(0);

                            final Map<String, String> roleExternalPermissions;
                            final String externalPermissionsName;
                            if (!roles.containsKey(role)) {
                                errors.addError(createError(externalAceNode, ROLE_DOESNT_EXIST, "External ACE defined for a role which does not exist")
                                        .addExtraInfo("role", role));
                            } else if (!(roleExternalPermissions = roles.get(role).getExternalPermissions())
                                    .containsKey(externalPermissionsName = externalAceNode.getPropertyAsString(J_EXTERNAL_PERMISSIONS_NAME))) {
                                errors.addError(createError(externalAceNode, INVALID_EXTERNAL_PERMISSIONS)
                                        .addExtraInfo("role", role)
                                        .addExtraInfo("external-permissions-name", externalPermissionsName)
                                        .addExtraInfo("expected-external-permissions-names", roleExternalPermissions.keySet()));
                            } else {
                                final String externalAcePathPattern = roleExternalPermissions.get(externalPermissionsName);
                                final String expectedPath = getExpectedExternalAcePath(externalAceNode, srcAce, externalAcePathPattern);
                                if (!StringUtils.equals(expectedPath, externalAceNode.getPath())) {
                                    errors.addError(createError(externalAceNode, INVALID_EXTERNAL_ACE_PATH)
                                            .addExtraInfo("ace-uuid", srcAceIdentifier, true)
                                            .addExtraInfo("ace-path", srcAce.getPath(), true)
                                            .addExtraInfo("role", role)
                                            .addExtraInfo("external-permissions-name", externalPermissionsName)
                                            .addExtraInfo("external-permissions-path", externalAcePathPattern)
                                            .addExtraInfo("external-ace-expected-path", expectedPath, true));
                                }
                            }

                            if (!srcAceRoles.contains(role)) {
                                errors.addError(createError(externalAceNode, ROLES_DIFFER_ON_SOURCE_ACE, "External ACE defined for a role which is not defined on the source ACE")
                                        .addExtraInfo("role", role)
                                        .addExtraInfo("ace-uuid", srcAceIdentifier, true)
                                        .addExtraInfo("ace-path", srcAce.getPath(), true)
                                        .addExtraInfo("ace-roles", srcAceRoles));
                            }
                        }
                    }
                }
            }
            CollectionUtils.getCardinalityMap(srcAceUuids).entrySet().stream()
                    .filter(entry -> entry.getValue() > 1)
                    .map(entry -> createError(externalAceNode, DUPLICATED_REF_SRC_ACE)
                            .addExtraInfo("ace-uuid", entry.getKey(), true)
                            .addExtraInfo("duplicate-count", entry.getValue()))
                    .forEach(errors::addError);
        }
    }

    // An external ACE of the ACE is a jnt:externalAce which references it, for the external permissions
    private boolean hasExternalAce(JCRNodeWrapper aceNode, String externalPermissions) throws RepositoryException {
        final PropertyIterator references = aceNode.getWeakReferences();
        while (references.hasNext()) {
            final Node extAce = references.nextProperty().getParent();
            if (extAce.isNodeType(JNT_EXTERNAL_ACE) && extAce.hasProperty(J_EXTERNAL_PERMISSIONS_NAME)
                    && StringUtils.equals(externalPermissions, extAce.getProperty(J_EXTERNAL_PERMISSIONS_NAME).getString()))
                return true;
        }
        return false;
    }

    /*
     * Whether the ACL listener creates the external ACE of a GRANT ACE, as AclListener.createOrUpdateExternalACE decides
     * it: it creates none when the node of its scope does not exist in the workspace of the ACE, for example the
     * formFactory folder of a site without forms, nor, for a scope in the current site, when the principal can't be
     * resolved or belongs to another site than the one of this node. Such an external ACE is not missing.
     */
    private boolean isExternalAceExpected(JCRNodeWrapper ace, String scope) throws RepositoryException {
        final Matcher matcher = CURRENT_SITE_PATTERN.matcher(scope);
        final boolean inCurrentSite = matcher.find();
        final JCRSiteNode aceSite = ace.getResolveSite();
        if (inCurrentSite && aceSite == null) return false;
        final String path = inCurrentSite ? matcher.replaceFirst(Matcher.quoteReplacement(aceSite.getPath())) : scope;
        final JCRSessionWrapper session = ace.getSession();
        if (!session.nodeExists(path)) return false;
        if (!inCurrentSite) return true;

        if (!ace.hasProperty(J_PRINCIPAL)) return false;
        if (userService == null) userService = BundleUtils.getOsgiService(JahiaUserManagerService.class, null);
        if (groupService == null) groupService = BundleUtils.getOsgiService(JahiaGroupManagerService.class, null);
        final JCRNodeWrapper principal = getPrincipal(aceSite.getSiteKey(), ace.getPropertyAsString(J_PRINCIPAL));
        final JCRSiteNode principalSite = principal == null ? null : principal.getResolveSite();
        if (principalSite == null) return false;
        if (StringUtils.equals(principalSite.getSiteKey(), JahiaSitesService.SYSTEM_SITE_KEY)) return true;
        final JCRSiteNode scopeSite = session.getNode(path).getResolveSite();
        return scopeSite != null && StringUtils.equals(principalSite.getSiteKey(), scopeSite.getSiteKey());
    }

    private List<String> getRoleNames(JCRNodeWrapper ace, ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) throws RepositoryException {
        return Arrays.stream(ace.getProperty(J_ROLES).getValues()).map(jcrValueWrapper -> {
            try {
                return jcrValueWrapper.getString();
            } catch (RepositoryException e) {
                if (errors != null) {
                    errors.addError(createFrameworkError(checkedNode, e));
                } else {
                    logger.error("", e);
                }
                return null;
            }
        }).filter(Objects::nonNull).sorted().collect(Collectors.toList());
    }

    private void checkRegularAce(JCRNodeWrapper aceNode, ContentIntegrityErrorList errors) throws RepositoryException {
        final boolean isGrantAce;
        final String aceType;
        if (!aceNode.hasProperty(J_ACE_TYPE)) {
            isGrantAce = false;
            aceType = StringUtils.EMPTY;
            errors.addError(createError(aceNode, NO_ACE_TYPE_PROP, "ACE without property ".concat(J_ACE_TYPE)));
        } else {
            aceType = aceNode.getPropertyAsString(J_ACE_TYPE);
            isGrantAce = StringUtils.equals(aceType, ACE_TYPE_GRANT);
        }

        if (aceNode.hasProperty(J_ROLES)) {
            for (String roleName : getRoleNames(aceNode, errors, aceNode)) {
                if (!roles.containsKey(roleName)) {
                    errors.addError(createError(aceNode, ROLE_DOESNT_EXIST, "ACE with a role that doesn't exist")
                            .addExtraInfo("role", roleName));
                } else if (isGrantAce) {
                    final Role role = roles.get(roleName);
                    for (String extPerm : role.getExternalPermissions().keySet()) {
                        if (!hasExternalAce(aceNode, extPerm) && isExternalAceExpected(aceNode, role.getExternalPermissions().get(extPerm)))
                            errors.addError(createError(aceNode, MISSING_EXTERNAL_ACE)
                                    .addExtraInfo("role", roleName)
                                    .addExtraInfo("external-permissions", extPerm)
                                    .addExtraInfo("external-ace-scope", role.getExternalPermissions().get(extPerm)));
                    }
                }
            }
        }

        if (!isGrantAce) {
            final PropertyIterator references = aceNode.getWeakReferences();
            String roles = null;
            while (references.hasNext()) {
                final Node extAce = references.nextProperty().getParent();
                if (extAce.isNodeType(JNT_EXTERNAL_ACE)) {
                    if (roles == null) {
                        if (aceNode.hasProperty(J_ROLES)) {
                            roles = String.join(SPACE, getRoleNames(aceNode, errors, aceNode));
                        } else {
                            roles = StringUtils.EMPTY;
                        }
                    }
                    errors.addError(createError(aceNode, ACE_NON_GRANT_WITH_EXTERNAL_ACE)
                            .addExtraInfo("ace-type", aceType)
                            .addExtraInfo("ace-roles", roles)
                            .addExtraInfo("external-ace", extAce.getPath(), true));
                }
            }
        }
    }

    private void checkPrincipalOnAce(JCRNodeWrapper node, ContentIntegrityErrorList errors) throws RepositoryException {
        if (!node.hasProperty(J_PRINCIPAL)) {
            errors.addError(createError(node, NO_PRINCIPAL));
            return;
        }

        final String principal = node.getProperty(J_PRINCIPAL).getString();
        final JCRSiteNode site = node.getResolveSite();
        final String siteKey = site == null ? null : site.getSiteKey();
        final JCRNodeWrapper principalNode = getPrincipal(siteKey, principal);
        if (principalNode == null) {
            errors.addError(createError(node, INVALID_PRINCIPAL)
                    .addExtraInfo("invalid principal", principal)
                    .addExtraInfo("site", siteKey)
                    .setExtraMsg(EXTRA_MSG_INVALID_PRINCIPAL));
        }
    }

    private JCRNodeWrapper getPrincipal(String site, String principal) {
        JCRNodeWrapper p = null;
        final String principalName = principal.substring(2);
        if (principal.startsWith("u:")) {
            p = userService.lookupUser(principalName, site);
        } else if (principal.startsWith("g:")) {
            p = groupService.lookupGroup(site, principalName);
            if (p == null) {
                p = groupService.lookupGroup(null, principalName);
            }
        }
        return p;
    }

    private void checkAceNodeName(JCRNodeWrapper ace, boolean isExternal, ContentIntegrityErrorList errors) {
        final String expectedNodeName = getExpectedNodeName(ace, isExternal);
        if (expectedNodeName != null && !StringUtils.equals(ace.getName(), expectedNodeName)) {
            errors.addError(createError(ace, INVALID_NODENAME)
                    .addExtraInfo("expected-nodename", expectedNodeName, true));
        }
    }

    /*
     * The name of an ACE is calculated from its type and its principal, GRANT_u_john, and the name of an external ACE
     * from its role, its external permissions and its principal
     */
    private String getExpectedNodeName(JCRNodeWrapper ace, boolean isExternal) {
        final String principal = ace.getPropertyAsString(J_PRINCIPAL);
        final String aceType = ace.getPropertyAsString(J_ACE_TYPE);
        // Without these properties, the expected name can't be calculated. Their absence is reported by NO_PRINCIPAL and NO_ACE_TYPE_PROP
        if (principal == null || (!isExternal && aceType == null)) return null;

        if (isExternal) {
            return new StringBuilder(EXTERNAL_ACE_NODENAME_PREFIX)
                    .append(ace.getPropertyAsString(J_ROLES))
                    .append(UNDERSCORE)
                    .append(ace.getPropertyAsString(J_EXTERNAL_PERMISSIONS_NAME))
                    .append(UNDERSCORE)
                    .append(JCRContentUtils.replaceColon(principal).replaceAll(SLASH, UNDERSCORE))
                    .toString();
        }
        return new StringBuilder(aceType)
                .append(UNDERSCORE)
                .append(JCRContentUtils.replaceColon(principal).replaceAll(SLASH, UNDERSCORE))
                .toString();
    }

    private void checkRolesProp(JCRNodeWrapper node, boolean isExternal, ContentIntegrityErrorList errors) throws RepositoryException {
        if (!node.hasProperty(J_ROLES)) {
            errors.addError(createError(node, NO_ROLES_PROP, String.format("%s without property j:roles", isExternal ? "External ACE" : "ACE")));
            return;
        }

        // An entry which denies a role gives no access: its principal needs no membership, as the ACL listener tells
        if (node.hasProperty(J_PRINCIPAL) && !isDenyAce(node)) {
            final String principalName = node.getProperty(J_PRINCIPAL).getString();
            JCRSiteNode site = null;
            JCRGroupNode sitePrivGroup = null;
            JCRNodeWrapper principal = null;
            for (String role : getRoleNames(node, errors, node)) {
                if (privilegedAccessRoles.contains(role)) {
                    if (site == null) site = node.getResolveSite();
                    if (site == null) {
                        errors.addError(createFrameworkError(node, "Impossible to calculate the site for " + node.getCanonicalPath()));
                        break;
                    }

                    if (sitePrivGroup == null)
                        sitePrivGroup = groupService.lookupGroup(site.getSiteKey(), SITE_PRIVILEGED_GROUPNAME, site.getSession());
                    if (sitePrivGroup != null) {
                        if (principal == null) {
                            principal = getPrincipal(site.getSiteKey(), principalName);
                            if (principal == null) {
                                // Already tracked as INVALID_PRINCIPAL
                                break;
                            }
                        }
                        if (!sitePrivGroup.isMember(principal)) {
                            errors.addError(createError(node, MISSING_SITE_PRIVILEGED_GRP_MEMBER)
                                    .addExtraInfo("site-privileged-grp", sitePrivGroup.getCanonicalPath())
                                    .addExtraInfo("principal", principalName, true)
                                    .addExtraInfo("role", role));
                        }
                    }
                }
            }
        }
    }

    @Override
    public boolean isFixable(ContentIntegrityError error) {
        return FIXABLE_ERRORS.contains(error.getErrorType());
    }

    /*
     * The repairs below were moved from the hidden ACE cleanup scripts (former package org.jahia.modules.aclcleanup).
     * They run through the integrity-fix command, after the scan: the state built during the scan has been reset,
     * so each repair works from the node and reloads the roles when needed.
     */
    @Override
    public boolean fixError(JCRNodeWrapper ace, ContentIntegrityError error) throws RepositoryException {
        // The errors of a scan of a previous version can be stored on an ACE outside of an ACL
        if (!Utils.isInAcl(ace)) return false;
        final ContentIntegrityErrorType errorType = error.getErrorType();
        if (errorType.equals(INVALID_PRINCIPAL)) {
            return removeRolesOfInvalidPrincipal(ace);
        }
        if (errorType.equals(NO_PRINCIPAL) || errorType.equals(NO_ACE_TYPE_PROP) || errorType.equals(INVALID_ACE_TYPE_PROP)
                || errorType.equals(NO_SOURCE_ACE_PROP) || errorType.equals(EMPTY_SOURCE_ACE_PROP)) {
            return deleteAce(ace);
        }
        if (errorType.equals(SOURCE_ACE_BROKEN_REF) || errorType.equals(SOURCE_ACE_NOT_TYPE_GRANT)
                || errorType.equals(ROLES_DIFFER_ON_SOURCE_ACE) || errorType.equals(INVALID_EXTERNAL_ACE_PATH)) {
            return removeInvalidSourceAces(ace);
        }
        if (errorType.equals(MISSING_EXTERNAL_ACE)) {
            return triggerAclListener(ace, error);
        }
        if (errorType.equals(INVALID_NODENAME)) {
            return renameAce(ace);
        }
        if (errorType.equals(INVALID_ROLES_PROP)) {
            return replaceExternalAce(ace);
        }
        if (errorType.equals(ROLE_DOESNT_EXIST)) {
            return removeMissingRoles(ace);
        }
        if (errorType.equals(DUPLICATED_REF_SRC_ACE)) {
            return removeDuplicatedSourceAces(ace);
        }
        if (errorType.equals(MISSING_SITE_PRIVILEGED_GRP_MEMBER)) {
            return addSitePrivilegedMember(ace);
        }
        return false;
    }

    private static boolean isDenyAce(JCRNodeWrapper ace) throws RepositoryException {
        return ace.hasProperty(J_ACE_TYPE) && StringUtils.equals(ACE_TYPE_DENY, ace.getPropertyAsString(J_ACE_TYPE));
    }

    /*
     * Rewrites the j:sourceAce property of an external ACE with each source once, in the order of their first reference,
     * with the listeners disabled since the sources do not change. Each workspace is fixed by its own error.
     */
    private boolean removeDuplicatedSourceAces(JCRNodeWrapper externalAce) throws RepositoryException {
        if (!externalAce.isNodeType(JNT_EXTERNAL_ACE) || !externalAce.hasProperty(J_SOURCE_ACE)) return false;
        final JCRValueWrapper[] values = externalAce.getProperty(J_SOURCE_ACE).getValues();
        final Map<String, Value> sources = new LinkedHashMap<>();
        for (JCRValueWrapper value : values) sources.putIfAbsent(value.getString(), value);
        if (sources.size() == values.length) return true;
        return executeWithDisabledListeners(() -> {
            externalAce.setProperty(J_SOURCE_ACE, sources.values().toArray(new Value[0]));
            externalAce.saveSession();
        });
    }

    /*
     * Adds the principal to the members of the group site-privileged of the site, as the ACL listener does when it grants
     * a privileged role. The membership is written in default, from where the groups are read in both workspaces.
     */
    private boolean addSitePrivilegedMember(JCRNodeWrapper ace) throws RepositoryException {
        if (isDenyAce(ace) || !ace.hasProperty(J_PRINCIPAL)) return false;
        final JCRSiteNode site = ace.getResolveSite();
        if (site == null) return false;
        if (userService == null) userService = BundleUtils.getOsgiService(JahiaUserManagerService.class, null);
        if (groupService == null) groupService = BundleUtils.getOsgiService(JahiaGroupManagerService.class, null);
        final JCRSessionWrapper defaultSession = JCRUtils.getSystemSession(EDIT_WORKSPACE, true);
        final JCRGroupNode group = groupService.lookupGroup(site.getSiteKey(), SITE_PRIVILEGED_GROUPNAME, defaultSession);
        final JCRNodeWrapper principal = getPrincipal(site.getSiteKey(), ace.getPropertyAsString(J_PRINCIPAL));
        if (group == null || principal == null) return false;
        if (group.isMember(principal)) return true;
        group.addMember(principal);
        defaultSession.save();
        return group.isMember(principal);
    }

    /*
     * An ACE without principal is fixed with the user or the group an administrator chooses, among the ones it can name:
     * without a value, as from the integrity-fix command, the ACE is deleted. An ACE without roles is fixed with the roles
     * an administrator chooses, among the ones which can be given at its place: without a value, the right roles can't be
     * guessed, and it is not fixed.
     */
    @Override
    public FixValuesDefinition getFixValuesDefinition(JCRNodeWrapper ace, ContentIntegrityError error) throws RepositoryException {
        if (NO_PRINCIPAL.equals(error.getErrorType())) return AclPrincipals.getFixValuesDefinition(ace);
        if (NO_ROLES_PROP.equals(error.getErrorType())) return AclRoles.getFixValuesDefinition(ace);
        return null;
    }

    @Override
    public boolean fixError(JCRNodeWrapper ace, ContentIntegrityError error, List<String> values) throws RepositoryException {
        return fixErrors(ace, Collections.singletonList(error), Collections.singletonList(values));
    }

    /*
     * The principal and the roles of an ACE are both mandatory: when both are missing, they are written then the ACE is saved
     * once, with the listeners enabled, so that the ACL listener updates what depends on it. A property set since the scan,
     * for example by the fix of another error, is fixed.
     */
    @Override
    public boolean fixErrors(JCRNodeWrapper ace, List<ContentIntegrityError> errors, List<List<String>> values) throws RepositoryException {
        if (!Utils.isInAcl(ace)) return false;
        final List<RepairUtils.JcrOperation> writes = new ArrayList<>(errors.size());
        for (int i = 0; i < errors.size(); i++) {
            final ContentIntegrityErrorType errorType = errors.get(i).getErrorType();
            final List<String> typedValues = values.get(i) == null ? Collections.emptyList() : values.get(i).stream()
                    .filter(StringUtils::isNotBlank)
                    .collect(Collectors.toList());
            if (NO_PRINCIPAL.equals(errorType)) {
                if (!ace.hasProperty(J_PRINCIPAL)) writes.add(() -> AclPrincipals.writePrincipal(ace, typedValues));
            } else if (NO_ROLES_PROP.equals(errorType)) {
                if (!ace.hasProperty(J_ROLES) || ace.getProperty(J_ROLES).getValues().length == 0) {
                    writes.add(() -> AclRoles.writeRoles(ace, typedValues));
                }
            } else {
                return false;
            }
        }
        if (writes.isEmpty()) return true;

        try {
            for (RepairUtils.JcrOperation write : writes) write.execute();
            ace.saveSession();
        } catch (RepositoryException e) {
            // The system session is shared: a rejected value must not stay pending in it
            ace.getSession().refresh(false);
            throw e;
        }
        return true;
    }

    private boolean removeRolesOfInvalidPrincipal(JCRNodeWrapper ace) throws RepositoryException {
        // The live copies of the roles are corrected by the publication of the ACL, not by a change in live
        if (!EDIT_WORKSPACE.equals(ace.getSession().getWorkspace().getName())) return publishRemovedRolesOfInvalidPrincipal(ace);

        if (ace.isNodeType(JNT_EXTERNAL_ACE)) return removeRolesOfInvalidPrincipalFromSources(ace);

        final JCRNodeWrapper node = ace.getParent().getParent();
        final String principal = ace.getPropertyAsString(J_PRINCIPAL);
        final JCRPropertyWrapper aceRoles = ace.getProperty(J_ROLES);
        // Read before the fix empties the ACE: changeRoles removes an entry left without roles on some versions, as
        // the sibling fixes do with the identifiers they read after their change
        final String aceIdentifier = ace.getIdentifier();
        final JCRNodeWrapper acl = ace.getParent();
        final Map<String, String> rolesRem = new HashMap<>();
        for (JCRValueWrapper r : aceRoles.getValues()) {
            rolesRem.put(r.getString(), "REMOVE");
        }
        // Read before the fix changes the ACL: the publication below carries the correction of the fix only when the
        // ACL held no other unpublished change than the entries of the invalid principal
        final boolean aclInSyncWithLive = RepairUtils.isAclInSyncWithLive(node, principal);
        if (node.changeRoles(principal, rolesRem)) {
            node.saveSession();
            // changeRoles reports a success even when it has changed nothing: the entry is read again
            if (holdsRoles(EDIT_WORKSPACE, aceIdentifier, principal)) {
                throw new RepositoryException("The entry still grants its roles to the invalid principal after the change of its roles");
            }
            // The live copies of the roles of the invalid principal would stay otherwise: the published ACE only is
            // corrected, as the other ACE fixes do
            if (JCRUtils.nodeExists(aceIdentifier, JCRUtils.getSystemSession(LIVE_WORKSPACE, true))) {
                RepairUtils.publishAclAsRoot(acl, aclInSyncWithLive);
            }
            return true;
        }
        return false;
    }

    /*
     * In live, the roles of the invalid principal are removed by the publication of the ACL of the default workspace. The
     * ACE still holding them in default is fixed there first, which publishes the ACL. When default is already fixed, for
     * example by a version which did not publish the ACL, the ACL is published when it differs from live by the entries
     * of the invalid principal only: otherwise its other unpublished changes await a review, and the error stays.
     */
    private boolean publishRemovedRolesOfInvalidPrincipal(JCRNodeWrapper liveAce) throws RepositoryException {
        final String principal = liveAce.getPropertyAsString(J_PRINCIPAL);
        final String aceIdentifier = liveAce.getIdentifier();
        final String nodeIdentifier = liveAce.getParent().getParent().getIdentifier();
        final JCRSessionWrapper defaultSession = JCRUtils.getSystemSession(EDIT_WORKSPACE, true);
        if (principal == null || defaultSession == null || !JCRUtils.nodeExists(nodeIdentifier, defaultSession)) return false;

        if (JCRUtils.nodeExists(aceIdentifier, defaultSession)) {
            final JCRNodeWrapper defaultAce = defaultSession.getNodeByIdentifier(aceIdentifier);
            if (StringUtils.equals(principal, defaultAce.getPropertyAsString(J_PRINCIPAL)) && defaultAce.hasProperty(J_ROLES)
                    && defaultAce.getProperty(J_ROLES).getValues().length > 0) {
                return removeRolesOfInvalidPrincipal(defaultAce) && !holdsRolesInLive(aceIdentifier, principal);
            }
        }

        final JCRNodeWrapper defaultNode = defaultSession.getNodeByIdentifier(nodeIdentifier);
        if (!defaultNode.hasNode(ACL)) return false;
        if (!RepairUtils.isAclInSyncWithLive(defaultNode, principal)) {
            logger.warn("{} is not published by the fix, since it has other unpublished changes than the roles of {}: publish it once they are reviewed",
                    defaultNode.getNode(ACL).getPath(), principal);
            return false;
        }
        RepairUtils.publishAclAsRoot(defaultNode.getNode(ACL), true);
        return !holdsRolesInLive(aceIdentifier, principal);
    }

    /*
     * The roles of an external entry come from its sources (j:sourceAce), the entries of the same principal which grant
     * them on other nodes: their roles are removed, and the ACL listener then removes the external entry. An external
     * entry whose sources grant its roles to other principals is kept by the listener: the fix fails, and tells it.
     */
    private boolean removeRolesOfInvalidPrincipalFromSources(JCRNodeWrapper externalAce) throws RepositoryException {
        final String principal = externalAce.getPropertyAsString(J_PRINCIPAL);
        final String aceIdentifier = externalAce.getIdentifier();
        if (principal == null) return false;
        final List<JCRNodeWrapper> sources = new ArrayList<>();
        if (externalAce.hasProperty(J_SOURCE_ACE)) {
            for (JCRValueWrapper value : externalAce.getProperty(J_SOURCE_ACE).getValues()) {
                try {
                    final JCRNodeWrapper source = value.getNode();
                    if (source != null && StringUtils.equals(principal, source.getPropertyAsString(J_PRINCIPAL))
                            && source.hasProperty(J_ROLES) && source.getProperty(J_ROLES).getValues().length > 0) {
                        sources.add(source);
                    }
                } catch (RepositoryException ignored) {
                    // A broken source is reported by SOURCE_ACE_BROKEN_REF
                }
            }
        }
        for (JCRNodeWrapper source : sources) {
            if (!removeRolesOfInvalidPrincipal(source)) return false;
        }
        if (!holdsRoles(EDIT_WORKSPACE, aceIdentifier, principal)) return true;
        // Without the path, so that the fix of all the errors counts the failures of the same cause together
        throw new RepositoryException("The external entry still grants its roles to the invalid principal: none of its sources " +
                "(j:sourceAce) grants them to this principal, so that the ACL listener keeps it. Delete the external entry");
    }

    private static boolean holdsRolesInLive(String aceIdentifier, String principal) throws RepositoryException {
        return holdsRoles(LIVE_WORKSPACE, aceIdentifier, principal);
    }

    private static boolean holdsRoles(String workspace, String aceIdentifier, String principal) throws RepositoryException {
        final JCRSessionWrapper session = JCRUtils.getSystemSession(workspace, true);
        if (session == null || !JCRUtils.nodeExists(aceIdentifier, session)) return false;
        final JCRNodeWrapper ace = session.getNodeByIdentifier(aceIdentifier);
        return StringUtils.equals(principal, ace.getPropertyAsString(J_PRINCIPAL)) && ace.hasProperty(J_ROLES)
                && ace.getProperty(J_ROLES).getValues().length > 0;
    }

    /**
     * Rewrites the j:sourceAce property of an external ACE without its invalid values, and deletes the external ACE
     * when no valid source remains. A source is invalid when it can't be resolved, when it is not of type GRANT, or
     * when the role or the location of the external ACE do not match it.
     */
    private boolean removeInvalidSourceAces(JCRNodeWrapper externalAce) throws RepositoryException {
        if (!externalAce.isNodeType(JNT_EXTERNAL_ACE) || !externalAce.hasProperty(J_SOURCE_ACE)) return false;
        if (roles.isEmpty()) loadRoles();

        final JCRValueWrapper[] values = externalAce.getProperty(J_SOURCE_ACE).getValues();
        final List<Value> validSources = new ArrayList<>();
        for (JCRValueWrapper value : values) {
            if (isValidSourceAce(externalAce, value)) validSources.add(value);
        }
        if (validSources.size() == values.length) return false;
        if (validSources.isEmpty()) return deleteExternalAce(externalAce);

        return executeWithDisabledListeners(() -> {
            externalAce.setProperty(J_SOURCE_ACE, validSources.toArray(new Value[0]));
            externalAce.saveSession();
        });
    }

    private boolean isValidSourceAce(JCRNodeWrapper externalAce, JCRValueWrapper value) throws RepositoryException {
        JCRNodeWrapper srcAce = null;
        try {
            srcAce = value.getNode();
        } catch (RepositoryException ignored) {
        }
        if (srcAce == null) {
            // In live, a source ACE which is not published yet still exists in the default workspace
            return JCRUtils.isInLiveWorkspace(externalAce)
                    && JCRUtils.nodeExists(value.getString(), JCRUtils.getSystemSession(EDIT_WORKSPACE, true));
        }
        if (srcAce.hasProperty(J_ACE_TYPE) && !StringUtils.equals(ACE_TYPE_GRANT, srcAce.getPropertyAsString(J_ACE_TYPE))) {
            return false;
        }
        if (!externalAce.hasProperty(J_ROLES) || !srcAce.hasProperty(J_ROLES)) return true;

        final List<String> externalAceRoles = getRoleNames(externalAce, null, externalAce);
        if (externalAceRoles.size() != 1) return true;
        final String role = externalAceRoles.get(0);
        if (!getRoleNames(srcAce, null, externalAce).contains(role)) return false;

        final Role roleDef = roles.get(role);
        final String externalPermissionsName = externalAce.getPropertyAsString(J_EXTERNAL_PERMISSIONS_NAME);
        if (roleDef == null || !roleDef.getExternalPermissions().containsKey(externalPermissionsName)) return true;
        return StringUtils.equals(getExpectedExternalAcePath(externalAce, srcAce, roleDef.getExternalPermissions().get(externalPermissionsName)), externalAce.getPath());
    }

    private String getExpectedExternalAcePath(JCRNodeWrapper externalAce, JCRNodeWrapper srcAce, String externalAcePathPattern) throws RepositoryException {
        final StringBuilder expectedPath = new StringBuilder();
        final Matcher matcher = CURRENT_SITE_PATTERN.matcher(externalAcePathPattern);
        if (matcher.find()) {
            expectedPath.append(matcher.replaceFirst(srcAce.getResolveSite().getPath()));
        } else {
            expectedPath.append(externalAcePathPattern);
        }
        if (expectedPath.length() == 0 || expectedPath.charAt(expectedPath.length() - 1) != JCR_PATH_SEPARATOR_CHAR) {
            expectedPath.append(JCR_PATH_SEPARATOR_CHAR);
        }
        return expectedPath.append(ACL).append(JCR_PATH_SEPARATOR).append(externalAce.getName()).toString();
    }

    /**
     * Saves the j:aceType of a GRANT ACE again, so that the ACL listener recreates its missing external ACE,
     * then publishes the ACL when the ACE is already published.
     */
    /*
     * The ACL listener creates the missing external ACE when the ACE is saved. It can't when an external ACE already sits
     * at the expected place for other external permissions: the error is then not fixed, and the ACE is not published.
     * An error stored by a scan of a version which did not tell when the listener creates no external ACE, such as for
     * a scope node which does not exist, is not an error: it is fixed without any change.
     */
    private boolean triggerAclListener(JCRNodeWrapper ace, ContentIntegrityError error) throws RepositoryException {
        if (!ace.hasProperty(J_ACE_TYPE)) {
            logger.error(String.format("Impossible to fix %s since it has no property %s", ace.getPath(), J_ACE_TYPE));
            return false;
        }
        final Object externalPermissions = error.getExtraInfos().get("external-permissions");
        final Object scope = error.getExtraInfos().get("external-ace-scope");
        if (scope != null && !isExternalAceExpected(ace, scope.toString())) {
            logger.info("No external ACE {} is expected for {}, as the ACL listener creates none for the scope {}: nothing to fix",
                    externalPermissions, ace.getPath(), scope);
            return true;
        }
        final boolean aclInSync = RepairUtils.isAclInSyncWithLive(ace.getParent().getParent());
        ace.setProperty(J_ACE_TYPE, ace.getPropertyAsString(J_ACE_TYPE));
        ace.saveSession();
        if (externalPermissions != null && !hasExternalAce(ace, externalPermissions.toString())) {
            logger.warn("The ACL listener did not create the external ACE {} of {}", externalPermissions, ace.getPath());
            return false;
        }
        if (JCRUtils.isInDefaultWorkspace(ace) && JCRUtils.nodeExists(ace.getIdentifier(), JCRUtils.getSystemSession(LIVE_WORKSPACE, true))) {
            RepairUtils.publishAclAsRoot(ace.getParent(), aclInSync);
        }
        return true;
    }

    /*
     * The ACE is renamed with the name calculated from its type and its principal. It is not fixed when an ACE already has
     * this name: two entries for one principal need an analysis. The listeners are disabled, since the content of the ACE
     * does not change, and its external ACE reference it by its identifier. The ACL is published when the ACE is.
     */
    private boolean renameAce(JCRNodeWrapper ace) throws RepositoryException {
        final boolean isExternal = ace.isNodeType(JNT_EXTERNAL_ACE);
        // The name of an external ACE is meaningful only with a single role which declares its external permissions:
        // INVALID_ROLES_PROP, ROLE_DOESNT_EXIST and INVALID_EXTERNAL_PERMISSIONS are fixed or analyzed first
        if (isExternal && !hasValidExternalPermissions(ace)) return false;
        final String expectedName = getExpectedNodeName(ace, isExternal);
        if (expectedName == null) return false;
        if (StringUtils.equals(ace.getName(), expectedName)) return true;
        final JCRNodeWrapper acl = ace.getParent();
        if (acl.hasNode(expectedName)) {
            logger.warn(String.format("Impossible to rename %s, since %s already exists", ace.getPath(), expectedName));
            return false;
        }
        final String destination = acl.getPath() + JCR_PATH_SEPARATOR + expectedName;
        final boolean aclInSync = RepairUtils.isAclInSyncWithLive(acl.getParent());
        if (!executeWithDisabledListeners(() -> {
            ace.getSession().move(ace.getPath(), destination);
            ace.saveSession();
        })) return false;
        if (JCRUtils.isInDefaultWorkspace(acl) && JCRUtils.nodeExists(ace.getIdentifier(), JCRUtils.getSystemSession(LIVE_WORKSPACE, true))) {
            RepairUtils.publishAclAsRoot(acl, aclInSync);
        }
        return true;
    }

    private boolean hasValidExternalPermissions(JCRNodeWrapper externalAce) throws RepositoryException {
        if (!externalAce.hasProperty(J_ROLES)) return false;
        final List<String> externalAceRoles = getRoleNames(externalAce, null, externalAce);
        if (externalAceRoles.size() != 1) return false;
        if (roles.isEmpty() && !loadRoles()) return false;
        final Role role = roles.get(externalAceRoles.get(0));
        return role != null && role.getExternalPermissions().containsKey(externalAce.getPropertyAsString(J_EXTERNAL_PERMISSIONS_NAME));
    }

    /*
     * An external ACE whose j:roles has no value, or several ones, is deleted. Then its source ACE are saved again, so that
     * the ACL listener creates the right external ACE, one per role.
     */
    private boolean replaceExternalAce(JCRNodeWrapper externalAce) throws RepositoryException {
        if (!externalAce.isNodeType(JNT_EXTERNAL_ACE)) return false;
        final List<JCRNodeWrapper> sources = new ArrayList<>();
        if (externalAce.hasProperty(J_SOURCE_ACE)) {
            for (JCRValueWrapper value : externalAce.getProperty(J_SOURCE_ACE).getValues()) {
                try {
                    sources.add(value.getNode());
                } catch (RepositoryException ignored) {
                    // A broken source is reported by SOURCE_ACE_BROKEN_REF
                }
            }
        }
        // Read before any change: an ACL which has other unpublished changes is not published by the fix
        final Map<String, Boolean> aclsInSync = new HashMap<>();
        for (JCRNodeWrapper source : sources) {
            aclsInSync.put(source.getIdentifier(), RepairUtils.isAclInSyncWithLive(source.getParent().getParent()));
        }
        if (!deleteExternalAce(externalAce)) return false;
        for (JCRNodeWrapper source : sources) {
            if (!source.hasProperty(J_ACE_TYPE) || !ACE_TYPE_GRANT.equals(source.getPropertyAsString(J_ACE_TYPE))) continue;
            source.setProperty(J_ACE_TYPE, ACE_TYPE_GRANT);
            source.saveSession();
            if (JCRUtils.isInDefaultWorkspace(source) && JCRUtils.nodeExists(source.getIdentifier(), JCRUtils.getSystemSession(LIVE_WORKSPACE, true))) {
                RepairUtils.publishAclAsRoot(source.getParent(), Boolean.TRUE.equals(aclsInSync.get(source.getIdentifier())));
            }
        }
        return true;
    }

    /*
     * The roles which don't exist are removed from the ACE. An ACE left without role, and an external ACE, whose single
     * role doesn't exist, are deleted. A role created again since the scan is kept.
     */
    private boolean removeMissingRoles(JCRNodeWrapper ace) throws RepositoryException {
        if (!ace.hasProperty(J_ROLES)) return true;
        if (roles.isEmpty() && !loadRoles()) return false;
        final List<String> aceRoles = getRoleNames(ace, null, ace);
        final List<String> kept = aceRoles.stream().filter(roles::containsKey).collect(Collectors.toList());
        if (kept.size() == aceRoles.size()) return true;
        if (ace.isNodeType(JNT_EXTERNAL_ACE)) return deleteExternalAce(ace);
        if (kept.isEmpty()) return deleteRegularAce(ace);

        final JCRNodeWrapper acl = ace.getParent();
        final JCRNodeWrapper node = acl.getParent();
        final boolean hadPendingModifications = hasPendingModifications(node);
        final boolean aclInSync = RepairUtils.isAclInSyncWithLive(node);
        ace.setProperty(J_ROLES, kept.toArray(new String[0]));
        node.saveSession();
        if (JCRUtils.isInDefaultWorkspace(node)) republish(node, acl, hadPendingModifications, aclInSync);
        return true;
    }

    private boolean deleteAce(JCRNodeWrapper ace) throws RepositoryException {
        return ace.isNodeType(JNT_EXTERNAL_ACE) ? deleteExternalAce(ace) : deleteRegularAce(ace);
    }

    /**
     * Deletes a regular ACE, with the listeners enabled so that its external ACE are cleaned too. In the default
     * workspace, the node is republished when it had no pending modification, otherwise only its ACL is.
     */
    private boolean deleteRegularAce(JCRNodeWrapper ace) throws RepositoryException {
        final JCRNodeWrapper acl = ace.getParent();
        final JCRNodeWrapper node = acl.getParent();
        final boolean hadPendingModifications = hasPendingModifications(node);
        final boolean aclInSync = RepairUtils.isAclInSyncWithLive(node);
        ace.remove();
        node.saveSession();
        if (JCRUtils.isInDefaultWorkspace(node)) republish(node, acl, hadPendingModifications, aclInSync);
        return true;
    }

    /*
     * Neither the node nor its ACL is published when the ACL had other unpublished changes before the fix: their
     * publication would publish those changes, such as a grant which awaits a review, with the one of the fix
     */
    private void republish(JCRNodeWrapper node, JCRNodeWrapper acl, boolean hadPendingModifications, boolean aclInSync) throws RepositoryException {
        if (node.isNodeType(JMIX_AUTO_PUBLISH)) return; // republished by the platform
        if (!aclInSync) {
            RepairUtils.publishAclAsRoot(acl, false);
            return;
        }

        if (!hadPendingModifications) {
            if (node.isNodeType(MIX_VERSIONABLE)) {
                publish(Collections.singletonList(node.getIdentifier()));
            } else {
                logger.warn(String.format("%s had no pending modification, but it can't be republished", node.getPath()));
            }
        } else if (isPublished(node)) {
            // Republishing the node would publish the pending modifications as well: only the ACL is published
            publish(Collections.singletonList(acl.getIdentifier()));
        } else {
            logger.warn(String.format("%s and its ACL can't be republished since the node has never been published", node.getPath()));
        }
    }

    /**
     * Deletes an external ACE with the listeners disabled, in the live workspace as well when it is deleted from the
     * default one, then deletes the ACL when it is left empty.
     */
    private boolean deleteExternalAce(JCRNodeWrapper externalAce) {
        return executeWithDisabledListeners(() -> {
            if (JCRUtils.isInDefaultWorkspace(externalAce)) {
                final JCRSessionWrapper liveSession = JCRUtils.getSystemSession(LIVE_WORKSPACE, true);
                if (JCRUtils.nodeExists(externalAce.getIdentifier(), liveSession)) {
                    final JCRNodeWrapper liveExternalAce = liveSession.getNodeByUUID(externalAce.getIdentifier());
                    final JCRNodeWrapper liveNode = liveExternalAce.getParent().getParent();
                    liveExternalAce.remove();
                    removeAclIfEmpty(liveNode);
                    liveSession.save();
                }
            }
            final JCRNodeWrapper node = externalAce.getParent().getParent();
            externalAce.remove();
            removeAclIfEmpty(node);
            node.saveSession();
        });
    }

    /*
     * An ACL without entry which breaks the inheritance is kept: it still denies the roles granted on the ancestors
     */
    private void removeAclIfEmpty(JCRNodeWrapper node) throws RepositoryException {
        if (!node.hasNode(ACL)) return;
        final JCRNodeWrapper acl = node.getNode(ACL);
        if (acl.getNodes().hasNext()) return;
        if (acl.hasProperty(J_INHERIT) && !acl.getProperty(J_INHERIT).getBoolean()) return;
        acl.remove();
        if (node.isNodeType(JMIX_ACCESS_CONTROLLED)) node.removeMixin(JMIX_ACCESS_CONTROLLED);
    }

    private boolean hasPendingModifications(JCRNodeWrapper node) throws RepositoryException {
        if (!isPublished(node) || !node.hasProperty(JCR_LASTMODIFIED)) return true;
        final Calendar lastModified = node.getProperty(JCR_LASTMODIFIED).getDate();
        final Calendar lastPublished = node.getProperty(LASTPUBLISHED).getDate();
        return lastModified.after(lastPublished);
    }

    private boolean isPublished(JCRNodeWrapper node) throws RepositoryException {
        return node.hasProperty(LASTPUBLISHED) && node.hasProperty(PUBLISHED) && node.getProperty(PUBLISHED).getBoolean();
    }

    private void publish(List<String> uuids) throws RepositoryException {
        RepairUtils.publishAsRoot(uuids, EDIT_WORKSPACE, LIVE_WORKSPACE);
    }

    private boolean executeWithDisabledListeners(JcrOperation operation) {
        JCRObservationManager.setAllEventListenersDisabled(true);
        try {
            operation.execute();
            return true;
        } catch (RepositoryException e) {
            logger.error("", e);
            return false;
        } finally {
            JCRObservationManager.setAllEventListenersDisabled(false);
        }
    }

    @FunctionalInterface
    private interface JcrOperation {
        void execute() throws RepositoryException;
    }

    private static class Role {
        private final String name;
        private final Map<String, String> externalPermissions = new HashMap<>();
        private final boolean privileged;

        public Role(JCRNodeWrapper roleNode) throws RepositoryException {
            name = roleNode.getName();
            privileged = roleNode.hasProperty(J_PRIVILEGED_ACCESS) && roleNode.getProperty(J_PRIVILEGED_ACCESS).getBoolean();
        }

        public String getName() {
            return name;
        }

        public Map<String, String> getExternalPermissions() {
            return externalPermissions;
        }

        public void addExternalPermission(String name, String path) {
            externalPermissions.put(name, path);
        }

        public boolean isPrivileged() {
            return privileged;
        }
    }
}
