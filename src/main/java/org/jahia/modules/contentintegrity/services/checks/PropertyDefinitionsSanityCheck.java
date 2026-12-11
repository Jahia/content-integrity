package org.jahia.modules.contentintegrity.services.checks;

import org.apache.commons.collections.CollectionUtils;
import org.apache.commons.collections.MapUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.jackrabbit.core.value.InternalValue;
import org.apache.jackrabbit.spi.commons.nodetype.constraint.ValueConstraint;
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
import org.jahia.modules.external.ExternalNodeImpl;
import org.jahia.osgi.BundleUtils;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRPropertyWrapper;
import org.jahia.services.content.JCRSessionFactory;
import org.jahia.services.content.decorator.JCRSiteNode;
import org.jahia.services.content.decorator.validation.AdvancedGroup;
import org.jahia.services.content.decorator.validation.AdvancedSkipOnImportGroup;
import org.jahia.services.content.decorator.validation.DefaultSkipOnImportGroup;
import org.jahia.services.content.decorator.validation.JCRNodeValidator;
import org.jahia.services.content.nodetypes.ExtendedNodeType;
import org.jahia.services.content.nodetypes.ExtendedPropertyDefinition;
import org.jahia.services.content.nodetypes.NodeTypeRegistry;
import org.osgi.service.component.annotations.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.PathNotFoundException;
import javax.jcr.Property;
import javax.jcr.PropertyIterator;
import javax.jcr.PropertyType;
import javax.jcr.RepositoryException;
import javax.jcr.Value;
import javax.jcr.ValueFactory;
import javax.jcr.ValueFormatException;
import javax.jcr.nodetype.ConstraintViolationException;
import javax.jcr.nodetype.NoSuchNodeTypeException;
import javax.jcr.nodetype.PropertyDefinition;
import javax.validation.ConstraintViolation;
import javax.validation.Validator;
import javax.validation.groups.Default;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collection;
import java.util.Collections;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.jahia.modules.contentintegrity.api.Constants.JAHIANT_TRANSLATION;

@Component(service = ContentIntegrityCheck.class, immediate = true, property = {
        ContentIntegrityCheck.ExecutionCondition.SKIP_ON_NT + "=" + JAHIANT_TRANSLATION
})
public class PropertyDefinitionsSanityCheck extends AbstractContentIntegrityCheck implements ContentIntegrityCheck.IsConfigurable, ContentIntegrityCheck.SupportsIntegrityErrorFixWithValues {

    private static final Logger logger = LoggerFactory.getLogger(PropertyDefinitionsSanityCheck.class);

    private static final String CHECK_SITE_LANGS_ONLY_KEY = "site-langs-only";
    private static final String CHECK_NODE_VALIDATORS_KEY = "check-node-validators";
    private static final String JCR_VERSION_WRITES_PROPERTY = "org.apache.jackrabbit.version.writes";
    private static final String BINARY_VALUE_STR = "<binary>";
    private static final String FAILED_TO_CALCULATE_VALUE_STR = "<calculation error>";
    private static final Pattern REGEX_METACHARACTERS = Pattern.compile("[\\\\^$.|?*+()\\[\\]{}]");
    private static final String NON_I18N_PROP_VALIDATOR_ERROR_XTRA_MSG = "Non internationalized properties are tested for each available language. In case of constraint violation, the related errors might be duplicated if the validation does not involve internationalized properties";

    public static final ContentIntegrityErrorType EMPTY_MANDATORY_PROPERTY = createErrorType("EMPTY_MANDATORY_PROPERTY", "Missing mandatory property", true);
    public static final ContentIntegrityErrorType INVALID_VALUE_TYPE = createErrorType("INVALID_VALUE_TYPE", "The value does not match the type declared in the property definition", true);
    public static final ContentIntegrityErrorType INVALID_MULTI_VALUE_STATUS = createErrorType("INVALID_MULTI_VALUE_STATUS", "The single/multi value status differs between the value and the definition", true);
    public static final ContentIntegrityErrorType INVALID_VALUE_CONSTRAINT = createErrorType("INVALID_VALUE_CONSTRAINT", "The value does not match the constraint declared in the property definition", true);
    public static final ContentIntegrityErrorType INVALID_NODE_VALIDATION = createErrorType("INVALID_NODE_VALIDATION", "A node constraint is not validated", true);
    public static final ContentIntegrityErrorType UNDECLARED_PROPERTY = createErrorType("UNDECLARED_PROPERTY", "Undeclared property", true);

    private final ContentIntegrityCheckConfiguration configurations;

    private ExtendedNodeType jntTranslationNt;
    private final Map<String, Boolean> jntTranslationNtParents = new HashMap<>();
    private Map<String, Constructor<?>> validators;
    private Validator validatorFactoryBean;

    public PropertyDefinitionsSanityCheck() {
        configurations = new ContentIntegrityCheckConfiguration();
        getConfigurations().declareDefaultParameter(CHECK_SITE_LANGS_ONLY_KEY, Boolean.FALSE, ContentIntegrityCheckConfiguration.BOOLEAN_PARSER, "If true, only the translation sub-nodes related to an active language are checked when the node is in a site");
        getConfigurations().declareDefaultParameter(CHECK_NODE_VALIDATORS_KEY, Boolean.TRUE, ContentIntegrityCheckConfiguration.BOOLEAN_PARSER, "If false, the node validators are not checked (property constraints are checked no matter this configuration)");
    }

    @Override
    public ContentIntegrityCheckConfiguration getConfigurations() {
        return configurations;
    }

    private boolean checkSiteLangsOnly() {
        return (boolean) getConfigurations().getParameter(CHECK_SITE_LANGS_ONLY_KEY);
    }

    private boolean checkNodeValidators() {
        return (boolean) getConfigurations().getParameter(CHECK_NODE_VALIDATORS_KEY);
    }

    @Override
    protected void reset() {
        jntTranslationNt = null;
        jntTranslationNtParents.clear();
        validators = null;
        validatorFactoryBean = null;
    }

    @Override
    protected void initializeIntegrityTestInternal(JCRNodeWrapper node, Collection<String> excludedPaths) {
        try {
            jntTranslationNt = BundleUtils.getOsgiService(NodeTypeRegistry.class, null).getNodeType(JAHIANT_TRANSLATION);
        } catch (NoSuchNodeTypeException e) {
            logger.error(String.format("Impossible to load the definition of %s", JAHIANT_TRANSLATION), e);
            setScanDurationDisabled(true);
        }

        validators = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getDefaultProvider().getValidators();
        validatorFactoryBean = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getValidatorFactoryBean();
    }

    @Override
    public ContentIntegrityErrorList checkIntegrityBeforeChildren(JCRNodeWrapper node) {
        final ContentIntegrityErrorList errors = createEmptyErrorsList();

        checkMandatoryProperties(node, errors);
        checkExistingProperties(node, errors);
        checkNodeValidators(node, errors);

        return errors;
    }

    private void checkNodeValidators(JCRNodeWrapper node, ContentIntegrityErrorList errors) {
        if (!checkNodeValidators()) return;
        if (MapUtils.isEmpty(validators)) return;
        final AtomicBoolean nodeHasBeenChecked = new AtomicBoolean(false);
        try {
            doOnTranslationNodes(node, new TranslationNodeProcessor() {
                @Override
                public void execute(Node translationNode, String locale) throws RepositoryException {
                    checkNodeValidators(node, locale, errors);
                    nodeHasBeenChecked.set(true);
                }
            }, errors, node);
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(node, e));
        }
        if (!nodeHasBeenChecked.get()) JCRUtils.runJcrSupplierCallBack(() -> checkNodeValidators(node, null, errors));
    }

    private Void checkNodeValidators(JCRNodeWrapper node, String locale, ContentIntegrityErrorList errors) throws RepositoryException {
        final JCRNodeWrapper checkedNode = locale == null ? node :
                JCRUtils.runJcrSupplierCallBack(() -> JCRUtils.getSystemSession(node.getSession(), locale).getNode(node.getPath()), null, false);
        if (checkedNode == null) return null;

        validators.entrySet().stream()
                .filter(e -> JCRUtils.runJcrCallBack(e.getKey(), checkedNode::isNodeType, Boolean.FALSE))
                .map(Map.Entry::getValue)
                .map(c -> JCRUtils.runJcrSupplierCallBack(() -> this.createValidatorInstance(c, checkedNode, errors)))
                .filter(validator -> validator instanceof JCRNodeValidator)
                .map(validator -> {
                    final Set<ConstraintViolation<JCRNodeValidator>> constraintViolations = validatorFactoryBean.validate((JCRNodeValidator) validator, Default.class, DefaultSkipOnImportGroup.class);
                    if (!constraintViolations.isEmpty()) return constraintViolations;
                    return validatorFactoryBean.validate((JCRNodeValidator) validator, AdvancedGroup.class, AdvancedSkipOnImportGroup.class);
                })
                .filter(CollectionUtils::isNotEmpty)
                .flatMap(Collection::stream)
                .forEach(constraintViolation -> trackNodeConstraintViolation(constraintViolation, checkedNode, locale, errors));

        return null;
    }

    private Object createValidatorInstance(Constructor<?> constructor, JCRNodeWrapper node, ContentIntegrityErrorList errors) {
        try {
            return constructor.newInstance(node);
        } catch (InstantiationException | IllegalAccessException | InvocationTargetException e) {
            errors.addError(createFrameworkError(node, e));
            return null;
        }
    }

    private void checkMandatoryProperties(JCRNodeWrapper node, ContentIntegrityErrorList errors) {
        final Map<String, String> checkedProperties = new HashMap<>();
        doOnSupertypes(node, new SupertypeProcessor() {
            @Override
            public void execute(JCRNodeWrapper node, ExtendedNodeType extendedNodeType) throws RepositoryException {
                checkMandatoryPropertiesForType(node, extendedNodeType, checkedProperties, errors);
            }
        }, errors, node);
    }

    private void checkMandatoryPropertiesForType(JCRNodeWrapper node, ExtendedNodeType nodeType, Map<String, String> checkedProperties, ContentIntegrityErrorList errors) throws RepositoryException {
        final String nodeTypeName = nodeType.getName();
        final ExtendedPropertyDefinition[] extendedPropertyDefinitions = nodeType.getPropertyDefinitions();
        for (ExtendedPropertyDefinition propertyDefinition : extendedPropertyDefinitions) {
            final String propertyDefinitionName = propertyDefinition.getName();
            if (StringUtils.equals(propertyDefinitionName, Constants.PROPERTY_DEFINITION_NAME_WILDCARD)) continue;
            if (checkedProperties.containsKey(propertyDefinitionName)) {
                if (logger.isDebugEnabled()) {
                    logger.debug(String.format("Already encountered the property %s when checking the type %s on the node %s",
                            propertyDefinitionName, checkedProperties.get(propertyDefinitionName), node.getIdentifier()));
                }
                continue;
            }
            checkedProperties.put(propertyDefinitionName, nodeTypeName);
            if (!propertyDefinition.isMandatory()) continue;

            if (propertyDefinition.isInternationalized()) {
                doOnTranslationNodes(node, new TranslationNodeProcessor() {
                    @Override
                    public void execute(Node translationNode, String locale) throws RepositoryException {
                        checkMandatoryProperty(node, translationNode, propertyDefinitionName, propertyDefinition, locale, errors);
                    }
                }, errors, node);
            } else {
                final Node realNode = getRealNode(node, errors, node);
                if (realNode != null)
                    checkMandatoryProperty(node, realNode, propertyDefinitionName, propertyDefinition, null, errors);
            }
        }
    }

    private void checkMandatoryProperty(JCRNodeWrapper node, Node propertyNode, String pName,
                                        ExtendedPropertyDefinition propertyDefinition, String locale,
                                        ContentIntegrityErrorList errors) throws RepositoryException {
        if (StringUtils.equals(pName, Constants.PROPERTY_DEFINITION_NAME_WILDCARD)) return;
        if (!propertyDefinition.isMandatory()) return;
        if (node.getRealNode() instanceof ExternalNodeImpl || !areJcrVersionsWritten()) {
            final String declaringType = propertyDefinition.getDeclaringNodeType().getName();
            if (StringUtils.equals(declaringType, Constants.MIX_VERSIONABLE)) {
                return;
            }
            if (StringUtils.equals(declaringType, Constants.MIX_SIMPLEVERSIONABLE)) {
                return;
            }
        }

        if (!propertyNode.hasProperty(pName)) {
            trackMissingMandatoryValue(pName, propertyDefinition, node, locale, errors);
            return;
        }

        final Property property = propertyNode.getProperty(pName);
        if (isPropertyEmpty(property)) {
            trackMissingMandatoryValue(pName, propertyDefinition, node, locale, errors);
        }
    }

    private boolean isPropertyEmpty(Property property) throws RepositoryException {
        boolean isEmpty = true;
        if (property.isMultiple()) {
            for (Value value : property.getValues()) {
                isEmpty &= isValueEmpty(value);
            }
        } else {
            isEmpty = isValueEmpty(property.getValue());
        }
        return isEmpty;
    }

    private boolean isValueEmpty(Value value) throws RepositoryException {
        if (value == null) return true;
        if (value.getType() == PropertyType.BINARY) {
            try {
                value.getBinary();
                return false;
            } catch (RepositoryException re) {
                return true;
            }
        }
        return value.getString().length() <= 0;
    }

    private void checkExistingProperties(JCRNodeWrapper node, ContentIntegrityErrorList errors) {
        final Map<String, ExtendedPropertyDefinition> namedPropertyDefinitions = new HashMap<>();
        final Map<Integer, ExtendedPropertyDefinition> unstructuredPropertyDefinitions = new HashMap<>();
        loadPropertyDefinitions(node, namedPropertyDefinitions, unstructuredPropertyDefinitions, errors);

        try {
            final Node realNode = getRealNode(node, errors, node);
            if (realNode == null)
                return;

            checkExistingPropertiesInternal(realNode, null, node, namedPropertyDefinitions, unstructuredPropertyDefinitions, errors);
            doOnTranslationNodes(node, new TranslationNodeProcessor() {
                @Override
                public void execute(Node translationNode, String locale) throws RepositoryException {
                    loadPropertyDefinitions(node.getSession().getNodeByUUID(translationNode.getIdentifier()), namedPropertyDefinitions, null, errors);
                    checkExistingPropertiesInternal(translationNode, locale, node, namedPropertyDefinitions, unstructuredPropertyDefinitions, errors);
                }
            }, errors, node);
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(node, "Error while checking the existing properties on the node " + node.getPath(), e));
        }
    }

    private void loadPropertyDefinitions(JCRNodeWrapper node,
                                         Map<String, ExtendedPropertyDefinition> namedPropertyDefinitions,
                                         Map<Integer, ExtendedPropertyDefinition> unstructuredPropertyDefinitions,
                                         ContentIntegrityErrorList errors) {

        doOnSupertypes(node, true, new SupertypeProcessor() {
            @Override
            public void execute(JCRNodeWrapper node, ExtendedNodeType extendedNodeType) {
                namedPropertyDefinitions.putAll(extendedNodeType.getPropertyDefinitionsAsMap());
                if (unstructuredPropertyDefinitions == null) return;
                for (ExtendedPropertyDefinition propertyDefinition : extendedNodeType.getPropertyDefinitions()) {
                    if (StringUtils.equals(propertyDefinition.getName(), Constants.PROPERTY_DEFINITION_NAME_WILDCARD)) {
                        unstructuredPropertyDefinitions.put(getExtendedPropertyType(propertyDefinition), propertyDefinition);
                    }
                }
            }
        }, errors, node);
    }

    private void checkExistingPropertiesInternal(Node node, String locale, JCRNodeWrapper jahiaNode,
                                                 Map<String, ExtendedPropertyDefinition> namedPropertyDefinitions,
                                                 Map<Integer, ExtendedPropertyDefinition> unstructuredPropertyDefinitions,
                                                 ContentIntegrityErrorList errors) throws RepositoryException {
        if (node instanceof JCRNodeWrapper) throw new IllegalArgumentException("This method has to be executed on the real node");

        final boolean isI18n = StringUtils.isNotBlank(locale);
        final PropertyIterator properties = node.getProperties();

        while (properties.hasNext()) {
            final Property property = properties.nextProperty();
            final String pName = property.getName();

            boolean isUndeclared;
            PropertyDefinition propertyDefinition = null;
            if (node.isNodeType(Constants.JNT_EXTERNAL_PROVIDER_EXTENSION)) {
                final JCRPropertyWrapper p;
                try {
                    p = jahiaNode.getSession().getNode(node.getPath()).getProperty(pName);
                    /*
                    in case of an external node extension (e.g. the node written in Jackrabbit to complete the virtual node), the extension node inherits from
                    jmix:externalProviderExtension , but not the Jahia node. As a consequence, it is not possible to load the ExtendedPropertyDefinition.
                    if this case happens again with other types, a more generic solution would be
                        if (!jahiaNode.isNodeType(propertyDefinition.getDeclaringNodeType().getName())) continue;
                     */
                    if (StringUtils.equals(property.getDefinition().getDeclaringNodeType().getName(), Constants.JMIX_EXTERNAL_PROVIDER_EXTENSION))
                        continue;
                } catch (RepositoryException re) {
                    // The property exists only at extension node level, let's skip it
                    continue;
                }
                try {
                    propertyDefinition = p.getDefinition();
                    isUndeclared = false;
                } catch (RepositoryException re) {
                    isUndeclared = true;
                }
            } else {
                try {
                    propertyDefinition = property.getDefinition();
                } catch (RepositoryException e) {
                    // if the property is declared, but its value doesn't match the declared type, then property.getDefinition()
                    // raises an exception
                }
                /*
                in case of an external node extension (e.g. the node written in Jackrabbit to complete the virtual node), the extension node inherits from
                jmix:externalProviderExtension , but not the Jahia node. As a consequence, it is not possible to load the ExtendedPropertyDefinition.
                if this case happens again with other types, a more generic solution would be
                    if (!jahiaNode.isNodeType(propertyDefinition.getDeclaringNodeType().getName())) continue;
                 */
                if (propertyDefinition != null && StringUtils.equals(propertyDefinition.getDeclaringNodeType().getName(), Constants.JMIX_EXTERNAL_PROVIDER_EXTENSION))
                    continue;
                if (namedPropertyDefinitions.containsKey(pName)) {
                    if (isI18n && propertyDefinition != null) {
                        // A property of a translation node is declared by an internationalized definition, or by the
                        // translation node itself. A property whose definition is not internationalized, written in a
                        // translation node, is accepted by Jackrabbit through the residual definitions of jnt:translation,
                        // but Jahia reads it from the node: it is undeclared in the translation node
                        final ExtendedPropertyDefinition named = namedPropertyDefinitions.get(pName);
                        isUndeclared = !named.isInternationalized() &&
                                !isTranslationTypeParent(named.getDeclaringNodeType().getName());
                    } else {
                        isUndeclared = namedPropertyDefinitions.get(pName).isInternationalized() != isI18n;
                    }
                } else if (propertyDefinition != null && StringUtils.equals(propertyDefinition.getName(), Constants.PROPERTY_DEFINITION_NAME_WILDCARD)) {
                    isUndeclared = unstructuredPropertyDefinitions.keySet().stream().noneMatch(k -> areExtendedPropertyTypesCompliant(getExtendedPropertyType(property, isI18n, errors, jahiaNode), k));
                } else if (propertyDefinition != null) {
                    isUndeclared = false;
                    errors.addError(createFrameworkError(jahiaNode, String.format("The property %s is declared at Jackrabbit level, but not at Jahia level", property.getPath())));
                } else {
                    isUndeclared = true;
                }
            }

            if (isUndeclared) {
                trackUndeclaredProperty(pName, jahiaNode, locale, errors);
                continue;
            }

            // from here, the property is declared
            final ExtendedPropertyDefinition epd = getExtendedPropertyDefinition(propertyDefinition, property, isI18n, namedPropertyDefinitions, unstructuredPropertyDefinitions, errors, jahiaNode);
            if (epd == null) {
                errors.addError(createFrameworkError(jahiaNode, String.format("Impossible to load the property definition for the property %s on the node %s", pName, jahiaNode.getPath())));
                continue;
            }

            if (isPropertyEmpty(property)) continue;

            final int propertyXType = getExtendedPropertyType(property, isI18n, errors, jahiaNode);
            final int definitionXType = getExtendedPropertyType(epd);
            if (propertyXType != definitionXType) {
                if (multiValuedStatusDiffer(propertyXType, definitionXType)) {
                    trackInvalidMultiValuedStatus(pName, epd, jahiaNode, locale, errors);
                }
                if (baseTypeDiffer(propertyXType, definitionXType)) {
                    trackInvalidValueType(pName, epd, getValueType(property), jahiaNode, locale, errors);
                }
                continue;
            }

            // from here, the property is declared, and matches the definition structure
            checkPropertyConstraints(property, locale, epd, jahiaNode, errors);
        }
    }

    private void checkPropertyConstraints(Property property, String locale, ExtendedPropertyDefinition epd, JCRNodeWrapper jahiaNode, ContentIntegrityErrorList errors) throws RepositoryException {
        final boolean hasConstraints = epd.getValueConstraints() != null && epd.getValueConstraints().length > 0;
        if (!hasConstraints) return;

        final String pName = property.getName();
        if (epd.isMultiple()) {
            int idx = 0;
            for (Value value : property.getValues()) {
                checkValue(value, idx, pName, epd, jahiaNode, locale, errors);
                idx++;
            }
        } else {
            checkValue(property.getValue(), -1, pName, epd, jahiaNode, locale, errors);
        }
    }

    private void checkValue(Value value, int valueIdx,
                            String pName, ExtendedPropertyDefinition epd,
                            JCRNodeWrapper jahiaNode, String locale,
                            ContentIntegrityErrorList errors) throws RepositoryException {
        if (isValueEmpty(value)) return;
        if (!constraintIsValid(value, epd, errors, jahiaNode)) {
            trackInvalidValueConstraint(pName, epd, getPrintableValue(value, errors, jahiaNode), valueIdx, jahiaNode, locale, epd.getValueConstraints(), errors);
        }
    }

    private boolean constraintIsValid(Value value, ExtendedPropertyDefinition propertyDefinition, ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) {
        final ValueConstraint[] constraints = propertyDefinition.getValueConstraintObjects();
        if (constraints == null || constraints.length == 0) {
            // no constraints to check
            return true;
        }

        for (ValueConstraint constraint : constraints) {
            try {
                constraint.check(InternalValue.create(value, null, null));
                return true;
            } catch (ConstraintViolationException ignored) {
            } catch (RepositoryException e) {
                errors.addError(createFrameworkError(checkedNode, e));
            }
        }

        return false;
    }

    private int getValueType(Property property) throws RepositoryException {
        if (property.isMultiple()) {
            final Set<Integer> types = Arrays.stream(property.getValues())
                    .map(Value::getType)
                    .map(type -> type == PropertyType.REFERENCE ? PropertyType.WEAKREFERENCE : type)
                    .collect(Collectors.toSet());
            if (types.size() == 1) return types.iterator().next();
        } else {
            if (property.getValue() != null) {
                final int type = property.getValue().getType();
                return type == PropertyType.REFERENCE ? PropertyType.WEAKREFERENCE : type;
            }
        }
        return PropertyType.UNDEFINED;
    }

    private int getExtendedPropertyType(Property property, boolean isI18n, ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) {
        boolean isMultiple = false;
        try {
            isMultiple = property.isMultiple();
            return getExtendedPropertyType(getValueType(property), isI18n, isMultiple);
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(checkedNode, e));
            return getExtendedPropertyType(0, isI18n, isMultiple);
        }
    }

    private int getExtendedPropertyType(ExtendedPropertyDefinition epd) {
        return getExtendedPropertyType(epd.getRequiredType(), epd.isInternationalized(), epd.isMultiple());
    }

    private int getExtendedPropertyType(int type, boolean isI18n, boolean isMultiple) {
        int xType = type;
        if (isI18n) xType += 100;
        if (isMultiple) xType += 1000;
        return xType;
    }

    private boolean baseTypeDiffer(int propertyXType, int definitionXType) {
        final int definitionBaseType = definitionXType % 100;
        final int propertyBaseType = propertyXType % 100;
        if (propertyBaseType == PropertyType.WEAKREFERENCE && definitionBaseType == PropertyType.REFERENCE) return false;
        return definitionBaseType != PropertyType.UNDEFINED && propertyBaseType != definitionBaseType;
    }

    private boolean i18nStatusDiffer(int propertyXType, int definitionXType) {
        return Math.floor(propertyXType / 100d) != Math.floor(definitionXType / 100d);
    }

    private boolean multiValuedStatusDiffer(int propertyXType, int definitionXType) {
        return Math.floor(propertyXType / 1000d) != Math.floor(definitionXType / 1000d);
    }

    private boolean areExtendedPropertyTypesCompliant(int propertyXType, int definitionXType) {
        if (i18nStatusDiffer(propertyXType, definitionXType) || multiValuedStatusDiffer(propertyXType, definitionXType))
            return false;
        return !baseTypeDiffer(propertyXType, definitionXType);
    }

    private ExtendedPropertyDefinition getExtendedPropertyDefinition(PropertyDefinition propertyDefinition,
                                                                     Property property, boolean isI18n,
                                                                     Map<String, ExtendedPropertyDefinition> namedPropertyDefinitions,
                                                                     Map<Integer, ExtendedPropertyDefinition> unstructuredPropertyDefinitions,
                                                                     ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) throws RepositoryException {
        if (propertyDefinition == null) return namedPropertyDefinitions.get(property.getName());

        final String propertyDefinitionName = propertyDefinition.getName();
        if (StringUtils.equals(propertyDefinitionName, Constants.PROPERTY_DEFINITION_NAME_WILDCARD)) {
            if (isI18n && StringUtils.equals(propertyDefinition.getDeclaringNodeType().getName(), JAHIANT_TRANSLATION)) {
                final ExtendedPropertyDefinition epd = namedPropertyDefinitions.get(property.getName());
                if (epd != null && epd.isInternationalized()) return epd;
            }
            final List<Integer> compliantDefinitions = unstructuredPropertyDefinitions.keySet().stream()
                    .filter(k -> areExtendedPropertyTypesCompliant(getExtendedPropertyType(property, isI18n, errors, checkedNode), k))
                    .collect(Collectors.toList());
            if (CollectionUtils.isEmpty(compliantDefinitions)) return null;
            if (compliantDefinitions.size() == 1) return unstructuredPropertyDefinitions.get(compliantDefinitions.get(0));
            errors.addError(createFrameworkError(checkedNode, "Several unstructured definitions are available for the property " + property.getPath()));
            return null;
        } else {
            return namedPropertyDefinitions.get(propertyDefinitionName);
        }
    }

    private Node getRealNode(Node node, ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) {
        if (node instanceof JCRNodeWrapper) {
            if (((JCRNodeWrapper) node).getRealNode() instanceof ExternalNodeImpl) {
                try {
                    return ((ExternalNodeImpl) ((JCRNodeWrapper) node).getRealNode()).getExtensionNode(false);
                } catch (RepositoryException e) {
                    errors.addError(createFrameworkError(checkedNode, e));
                    return null;
                }
            } else {
                return ((JCRNodeWrapper) node).getRealNode();
            }
        } else {
            return node;
        }
    }

    private boolean isTranslationTypeParent(String type) {
        if (!jntTranslationNtParents.containsKey(type))
            jntTranslationNtParents.put(type, jntTranslationNt.isNodeType(type));
        return jntTranslationNtParents.get(type);
    }

    private static boolean areJcrVersionsWritten() {
        // Set to false by Jahia 8.2.4 and later, which write no JCR version
        return Boolean.parseBoolean(System.getProperty(JCR_VERSION_WRITES_PROPERTY, "true"));
    }

    private void trackMissingMandatoryValue(String propertyName, ExtendedPropertyDefinition propertyDefinition,
                                            JCRNodeWrapper node, String locale,
                                            ContentIntegrityErrorList errors) {
        trackError(EMPTY_MANDATORY_PROPERTY, propertyName, propertyDefinition, null, -1, -1, node, locale, null, errors);
    }

    private void trackInvalidValueConstraint(String propertyName, ExtendedPropertyDefinition propertyDefinition,
                                             String value, int valueIdx,
                                             JCRNodeWrapper node, String locale,
                                             String[] valueConstraints, ContentIntegrityErrorList errors) {
        final HashMap<String, Object> customExtraInfos = new HashMap<>();
        customExtraInfos.put("constraints", Arrays.toString(valueConstraints));
        trackError(INVALID_VALUE_CONSTRAINT, propertyName, propertyDefinition, value, valueIdx, -1, node, locale, customExtraInfos, errors);
    }

    private void trackInvalidValueType(String propertyName, ExtendedPropertyDefinition propertyDefinition,
                                       int valueType,
                                       JCRNodeWrapper node, String locale,
                                       ContentIntegrityErrorList errors) {
        trackError(INVALID_VALUE_TYPE, propertyName, propertyDefinition, null, -1, valueType, node, locale, null, errors);
    }

    private void trackInvalidMultiValuedStatus(String propertyName, ExtendedPropertyDefinition epd,
                                               JCRNodeWrapper node, String locale,
                                               ContentIntegrityErrorList errors) {
        trackError(INVALID_MULTI_VALUE_STATUS, propertyName, epd, null, -1, -1, node, locale, null, errors);
    }

    private void trackUndeclaredProperty(String propertyName,
                                         JCRNodeWrapper node, String locale,
                                         ContentIntegrityErrorList errors) {
        trackError(UNDECLARED_PROPERTY, propertyName, null, null, -1, -1, node, locale, null, errors);
    }

    private void trackNodeConstraintViolation(ConstraintViolation<JCRNodeValidator> constraintViolation,
                                              JCRNodeWrapper node,
                                              String locale,
                                              ContentIntegrityErrorList errors) {
        final HashMap<String, Object> customExtraInfos = new HashMap<>();
        String propertyName;
        final String propertyValue;
        // The constraints of the Jahia validators name the property they apply to in their attribute propertyName
        final Object propertyNameAttribute = constraintViolation.getConstraintDescriptor().getAttributes().get("propertyName");
        if (propertyNameAttribute instanceof String) propertyName = (String) propertyNameAttribute;
        else propertyName = constraintViolation.getPropertyPath().toString();

        ExtendedPropertyDefinition propertyDefinition;
        final String errorLocale;
        if (StringUtils.isNotBlank(propertyName)) {
            final String finalPropertyName = propertyName;
            // A validator can report a missing property: it has no value to print
            propertyValue = JCRUtils.runJcrSupplierCallBack(() -> node.hasProperty(finalPropertyName) ?
                    getPrintableValue(node.getProperty(finalPropertyName).getValue(), errors, node) : null);
            try {
                propertyDefinition = node.getApplicablePropertyDefinition(propertyName);
                if (propertyDefinition == null) {
                    propertyDefinition = node.getApplicablePropertyDefinition(propertyName.replaceFirst("_", ":"));
                }
            } catch (RepositoryException e) {
                errors.addError(createFrameworkError(node, e));
                propertyDefinition = null;
            }
            errorLocale = propertyDefinition != null && propertyDefinition.isInternationalized() ? locale : null;
        } else {
            propertyDefinition = null;
            errorLocale = null;
            propertyValue = null;
        }

        customExtraInfos.put("validator-message", constraintViolation.getMessage());
        customExtraInfos.put("language-used-for-validation", locale);
        final String extraMessage = errorLocale == null ? NON_I18N_PROP_VALIDATOR_ERROR_XTRA_MSG : null;
        trackError(INVALID_NODE_VALIDATION, propertyName, propertyDefinition, propertyValue, -1, -1, node, errorLocale, customExtraInfos, extraMessage, errors);
    }

    private void trackError(ContentIntegrityErrorType errorType,
                            String propertyName, ExtendedPropertyDefinition propertyDefinition,
                            String value, int valueIdx, int valueType,
                            JCRNodeWrapper node, String locale,
                            Map<String, Object> customExtraInfos, ContentIntegrityErrorList errors) {
        trackError(errorType, propertyName, propertyDefinition, value, valueIdx, valueType, node, locale, customExtraInfos, null, errors);
    }

    private void trackError(ContentIntegrityErrorType errorType,
                            String propertyName, ExtendedPropertyDefinition propertyDefinition,
                            String value, int valueIdx, int valueType,
                            JCRNodeWrapper node, String locale,
                            Map<String, Object> customExtraInfos, String extraMessage, ContentIntegrityErrorList errors) {
        final ContentIntegrityError error = createError(node, locale, errorType)
                .addExtraInfo("property-name", propertyName);
        if (propertyDefinition != null) {
            error.addExtraInfo("declaring-type", propertyDefinition.getDeclaringNodeType().getName());
        }
        if (value != null) {
            error.addExtraInfo("invalid-value", value, true);
            if (valueIdx >= 0 && propertyDefinition != null && propertyDefinition.isMultiple())
                error.addExtraInfo("value-index", valueIdx, true);
        }
        if (valueType >= 0) {
            error.addExtraInfo("value-type", PropertyType.nameFromValue(valueType));
            if (propertyDefinition != null)
                error.addExtraInfo("expected-value-type", PropertyType.nameFromValue(propertyDefinition.getRequiredType()));
        }
        if (customExtraInfos != null) {
            customExtraInfos.forEach(error::addExtraInfo);
        }
        if (StringUtils.isNotBlank(extraMessage)) error.setExtraMsg(extraMessage);

        errors.addError(error);
    }

    private void doOnTranslationNodes(JCRNodeWrapper node, TranslationNodeProcessor translationNodeProcessor,
                                      ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) throws RepositoryException {
        if (checkSiteLangsOnly() && Utils.getSiteKey(node.getPath()) != null) {
            final JCRSiteNode site = node.getResolveSite();
            final List<Locale> locales = node.getSession().getWorkspace().getName().equals(Constants.EDIT_WORKSPACE) ?
                    site.getLanguagesAsLocales() : site.getActiveLiveLanguagesAsLocales();
            for (Locale locale : locales) {
                final Node translationNode = JCRUtils.getI18N(node, locale);
                if (translationNode == null) continue;
                final Node realTranslationNode = getRealNode(translationNode, errors, checkedNode);
                if (realTranslationNode != null)
                    translationNodeProcessor.execute(realTranslationNode, locale.toString());
            }
        } else {
            final NodeIterator translationNodesIterator = node.getI18Ns();
            while (translationNodesIterator.hasNext()) {
                final Node translationNode = translationNodesIterator.nextNode();
                final Node realTranslationNode = getRealNode(translationNode, errors, checkedNode);
                if (realTranslationNode == null)
                    continue;
                final String locale = JCRUtils.getTranslationNodeLocale(translationNode);
                if (StringUtils.isBlank(locale)) {
                    errors.addError(createFrameworkError(checkedNode, String.format("Skipping a translation node since its language is invalid: %s", translationNode.getIdentifier())));
                    continue;
                }
                translationNodeProcessor.execute(realTranslationNode, locale);
            }
        }
    }

    private abstract static class TranslationNodeProcessor {

        public abstract void execute(Node translationNode, String locale) throws RepositoryException;
    }

    private void doOnSupertypes(JCRNodeWrapper node, SupertypeProcessor supertypeProcessor, ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) {
        doOnSupertypes(node, false, supertypeProcessor, errors, checkedNode);
    }

    private void doOnSupertypes(JCRNodeWrapper node, boolean reverseOrder, SupertypeProcessor supertypeProcessor,
                                ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) {
        final ExtendedNodeType primaryNodeType;
        final ExtendedNodeType[] mixinNodeTypes;
        try {
            primaryNodeType = node.getPrimaryNodeType();
            mixinNodeTypes = node.getMixinNodeTypes();
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(checkedNode, "Impossible to load the types of the node", e));
            return;
        }

        final List<ExtendedNodeType> superTypes = new ArrayList<>(mixinNodeTypes.length + 1);
        superTypes.add(primaryNodeType);
        superTypes.addAll(Arrays.asList(mixinNodeTypes));
        if (reverseOrder) Collections.reverse(superTypes);

        String identifier = null;
        try {
            identifier = node.getIdentifier();
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(checkedNode, e));
        }

        try {
            for (ExtendedNodeType superType : superTypes) {
                supertypeProcessor.execute(node, superType);
            }
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(checkedNode, "Error while checking the node " + identifier, e));
        }
    }

    private abstract static class SupertypeProcessor {

        public abstract void execute(JCRNodeWrapper node, ExtendedNodeType extendedNodeType) throws RepositoryException;
    }

    private String getPrintableValue(Value value, ContentIntegrityErrorList errors, JCRNodeWrapper checkedNode) {
        try {
            return value.getType() == PropertyType.BINARY ? BINARY_VALUE_STR : value.getString();
        } catch (RepositoryException e) {
            errors.addError(createFrameworkError(checkedNode, e));
            return FAILED_TO_CALCULATE_VALUE_STR;
        }
    }

    /*
     * From the jcr-scripts fixes:
     * - an undeclared property is removed, at the Jackrabbit level since it has no definition;
     * - an empty mandatory property, or a value which breaks a constraint, gets the default value of its
     *   definition. Without a default value, the right value can't be guessed: the error is left to fix by hand
     *   (the scripts read it from a values.txt file filled in by hand).
     */
    @Override
    public boolean fixError(JCRNodeWrapper node, ContentIntegrityError error) throws RepositoryException {
        final String propertyName = (String) error.getExtraInfo("property-name");
        if (StringUtils.isBlank(propertyName)) return false;
        final JCRNodeWrapper target = RepairUtils.getErrorTarget(node, error);

        if (error.getErrorType().equals(UNDECLARED_PROPERTY)) {
            // A property already removed, for example by the fix of another error, is fixed
            RepairUtils.runWithListenersDisabled(() -> RepairUtils.removePropertyRaw(target, propertyName));
            return true;
        }
        if (error.getErrorType().equals(EMPTY_MANDATORY_PROPERTY) || error.getErrorType().equals(INVALID_VALUE_CONSTRAINT)) {
            if (StringUtils.startsWith(target.getPath(), "/modules/")) return false;
            final ExtendedPropertyDefinition definition = getFixedPropertyDefinition(target, propertyName);
            final Value[] defaultValues = definition == null ? null : definition.getDefaultValues();
            if (defaultValues == null || defaultValues.length == 0) {
                logger.info("No default value for the property {} on {}: the error has to be fixed by hand", propertyName, target.getPath());
                return false;
            }
            RepairUtils.runWithListenersDisabled(() -> {
                if (definition.isMultiple()) target.setProperty(propertyName, defaultValues);
                else target.setProperty(propertyName, defaultValues[0]);
                target.saveSession();
            });
            return true;
        }
        if (INVALID_VALUE_TYPE.equals(error.getErrorType())) {
            if (StringUtils.startsWith(target.getPath(), "/modules/")) return false;
            return convertValues(target, propertyName);
        }
        return false;
    }

    /*
     * A value of the wrong type is converted to the type of its definition, when the conversion keeps it as it is, such as
     * the number 6 stored for a string definition: its text is the same once converted, and matches the constraints of the
     * definition. Otherwise its right value can't be guessed, and the property is left to fix by hand. The property is
     * rewritten with the listeners disabled, as the other fixes of the definitions do.
     */
    private boolean convertValues(JCRNodeWrapper target, String propertyName) throws RepositoryException {
        final ExtendedPropertyDefinition definition = getFixedPropertyDefinition(target, propertyName);
        final Node realNode = target.getRealNode();
        if (definition == null || !realNode.hasProperty(propertyName)) return false;
        final Property property = realNode.getProperty(propertyName);
        // The single or multiple status is INVALID_MULTI_VALUE_STATUS, not fixed here
        if (property.isMultiple() != definition.isMultiple()) return false;
        final int type = getFixValueType(definition);
        if (property.getType() == type) return true;

        final Value[] stored = property.isMultiple() ? property.getValues() : new Value[]{property.getValue()};
        final Value[] converted = new Value[stored.length];
        for (int i = 0; i < stored.length; i++) {
            final String text = stored[i].getString();
            try {
                converted[i] = createFixValue(target, text, type);
            } catch (RepositoryException e) {
                logger.info("The value {} of the property {} on {} can't be converted to {}: the error has to be fixed by hand",
                        text, propertyName, target.getPath(), PropertyType.nameFromValue(type));
                return false;
            }
            if (!StringUtils.equals(converted[i].getString(), text) || !constraintIsValid(converted[i], definition, createEmptyErrorsList(), target)) {
                logger.info("The value {} of the property {} on {} would change once converted to {}, or breaks the constraints of its definition: the error has to be fixed by hand",
                        text, propertyName, target.getPath(), PropertyType.nameFromValue(type));
                return false;
            }
        }
        RepairUtils.runWithListenersDisabled(() -> RepairUtils.replacePropertyRaw(realNode, propertyName, converted, definition.isMultiple()));
        target.getSession().refresh(false);
        return true;
    }

    /*
     * The right value of a property whose single or multiple status changed can't be guessed, nor the one of a value of the
     * wrong type which can't be converted, and a node validator tells no value: INVALID_VALUE_TYPE is offered a fix, which
     * fails when the value can't be converted as it is.
     */
    @Override
    public boolean isFixable(ContentIntegrityError error) {
        return UNDECLARED_PROPERTY.equals(error.getErrorType()) || INVALID_VALUE_TYPE.equals(error.getErrorType()) || takesValues(error);
    }

    /*
     * An empty mandatory property, and a value which breaks the constraints of its definition, take the values chosen or
     * typed by an administrator: the constraints which list the accepted values are offered as choices.
     */
    private boolean takesValues(ContentIntegrityError error) {
        return EMPTY_MANDATORY_PROPERTY.equals(error.getErrorType()) || INVALID_VALUE_CONSTRAINT.equals(error.getErrorType());
    }

    @Override
    public FixValuesDefinition getFixValuesDefinition(JCRNodeWrapper node, ContentIntegrityError error) throws RepositoryException {
        if (!takesValues(error)) return null;
        final String propertyName = (String) error.getExtraInfo("property-name");
        if (StringUtils.isBlank(propertyName)) return null;
        final JCRNodeWrapper target = RepairUtils.getErrorTarget(node, error);
        final ExtendedPropertyDefinition definition = getFixedPropertyDefinition(target, propertyName);
        if (definition == null) return null;

        final int type = getFixValueType(definition);
        final List<String> constraints = definition.getValueConstraints() == null ? Collections.emptyList() : Arrays.asList(definition.getValueConstraints());
        // On a string, a constraint is a regular expression: a list of literals is a list of choices
        final List<String> choices = type == PropertyType.STRING && !constraints.isEmpty() && constraints.stream().noneMatch(c -> REGEX_METACHARACTERS.matcher(c).find()) ?
                constraints : Collections.emptyList();
        final List<String> defaultValues = new ArrayList<>();
        try {
            final Value[] values = definition.getDefaultValues();
            if (values != null) {
                for (Value value : values) defaultValues.add(value.getString());
            }
        } catch (RepositoryException e) {
            logger.debug("Impossible to read the default values of the property {}", propertyName, e);
        }
        if (AclPrincipals.isAcePrincipal(target, propertyName)) {
            // The principal of an ACE gets its roles: it is chosen among the users and the groups which the ACE can name
            return AclPrincipals.getFixValuesDefinition(target);
        }
        if (AclRoles.isAceRoles(target, propertyName)) {
            // A role of an ACE gives permissions: it is chosen among the roles which can be given at the place of the ACE
            return AclRoles.getFixValuesDefinition(target);
        }
        if (!INVALID_VALUE_CONSTRAINT.equals(error.getErrorType())) {
            return new FixValuesDefinition(propertyName, PropertyType.nameFromValue(type), definition.isMultiple(), choices, constraints, defaultValues);
        }

        final String description = String.format("The value %s of the property %s does not match the constraints of its definition. %s",
                error.getExtraInfo("invalid-value"), propertyName,
                choices.isEmpty() ? "Type a value which matches them instead." : "Choose one of the accepted values instead.");
        return new FixValuesDefinition(propertyName, PropertyType.nameFromValue(type), definition.isMultiple(), choices, constraints,
                getValuesToCorrect(target, propertyName, definition, defaultValues), null, description);
    }

    /*
     * The values suggested to correct a value which breaks the constraints: on a multiple property, its other values are
     * kept, and the ones which break the constraints are left empty, to be chosen. An empty value is not set.
     */
    private List<String> getValuesToCorrect(JCRNodeWrapper target, String propertyName, ExtendedPropertyDefinition definition, List<String> defaultValues) {
        if (!definition.isMultiple()) return defaultValues.isEmpty() ? Collections.emptyList() : defaultValues.subList(0, 1);
        try {
            if (!target.hasProperty(propertyName)) return defaultValues;
            final List<String> values = new ArrayList<>();
            for (Value value : target.getProperty(propertyName).getValues()) {
                values.add(constraintIsValid(value, definition, createEmptyErrorsList(), target) ? value.getString() : "");
            }
            return values;
        } catch (RepositoryException e) {
            logger.debug("Impossible to read the values of the property {} on {}", propertyName, target.getPath(), e);
            return defaultValues;
        }
    }

    @Override
    public boolean fixError(JCRNodeWrapper node, ContentIntegrityError error, List<String> values) throws RepositoryException {
        return fixErrors(node, Collections.singletonList(error), Collections.singletonList(values));
    }

    /*
     * The values typed by an administrator are converted to the type of the definition, and checked against its constraints.
     * All the values are written before the node is saved once: a node is saved only once all its mandatory properties are
     * set, so two missing ones are fixed together.
     */
    @Override
    public boolean fixErrors(JCRNodeWrapper node, List<ContentIntegrityError> errors, List<List<String>> values) throws RepositoryException {
        final List<RepairUtils.JcrOperation> writes = new ArrayList<>(errors.size());
        boolean onAce = false;
        for (int i = 0; i < errors.size(); i++) {
            final ContentIntegrityError error = errors.get(i);
            if (!takesValues(error)) return false;
            final JCRNodeWrapper target = RepairUtils.getErrorTarget(node, error);
            writes.add(prepareFixValues(target, error, values.get(i)));
            onAce |= target.isNodeType("jnt:ace");
        }

        try {
            final RepairUtils.JcrOperation writeValues = () -> {
                for (RepairUtils.JcrOperation write : writes) write.execute();
                node.getSession().save();
            };
            // The ACL listener has to see a change of an ACE, for example to create the external ACE of a role
            if (onAce) writeValues.execute();
            else RepairUtils.runWithListenersDisabled(writeValues);
        } catch (RepositoryException e) {
            // The system session is shared: a rejected value must not stay pending in it
            node.getSession().refresh(false);
            throw e;
        }
        return true;
    }

    /*
     * Checks the values which fix the error, and returns the operation which writes them on the node, without saving it.
     */
    private RepairUtils.JcrOperation prepareFixValues(JCRNodeWrapper target, ContentIntegrityError error, List<String> values) throws RepositoryException {
        final String propertyName = (String) error.getExtraInfo("property-name");
        if (StringUtils.isBlank(propertyName)) throw new RepositoryException("The error does not name its property");
        if (StringUtils.startsWith(target.getPath(), "/modules/")) {
            throw new RepositoryException("The nodes under /modules are not fixed: deploy a fixed version of the module instead");
        }
        final ExtendedPropertyDefinition definition = getFixedPropertyDefinition(target, propertyName);
        if (definition == null) {
            throw new RepositoryException(String.format("No definition of the property %s on %s", propertyName, target.getPath()));
        }

        final List<String> typedValues = values == null ? Collections.emptyList() : values.stream()
                .filter(StringUtils::isNotBlank)
                .collect(Collectors.toList());
        if (typedValues.isEmpty()) throw new ValueFormatException(String.format("A value of the property %s is required", propertyName));
        if (!definition.isMultiple() && typedValues.size() > 1) {
            throw new ValueFormatException(String.format("The property %s takes a single value", propertyName));
        }
        if (AclPrincipals.isAcePrincipal(target, propertyName)) {
            return () -> AclPrincipals.writePrincipal(target, typedValues);
        }
        if (AclRoles.isAceRoles(target, propertyName)) {
            return () -> AclRoles.writeRoles(target, typedValues);
        }
        final int type = getFixValueType(definition);
        final Value[] jcrValues = new Value[typedValues.size()];
        for (int i = 0; i < jcrValues.length; i++) {
            final String value = typedValues.get(i);
            jcrValues[i] = createFixValue(target, type == PropertyType.STRING ? value : value.trim(), type);
            if (!constraintIsValid(jcrValues[i], definition, createEmptyErrorsList(), target)) {
                throw new ConstraintViolationException(String.format("The value %s does not match the constraints %s", value, Arrays.toString(definition.getValueConstraints())));
            }
        }
        return () -> {
            if (definition.isMultiple()) target.setProperty(propertyName, jcrValues);
            else target.setProperty(propertyName, jcrValues[0]);
        };
    }

    private ExtendedPropertyDefinition getFixedPropertyDefinition(JCRNodeWrapper target, String propertyName) throws RepositoryException {
        final JCRNodeWrapper definitionHolder = target.isNodeType(JAHIANT_TRANSLATION) ? target.getParent() : target;
        return definitionHolder.getApplicablePropertyDefinition(propertyName);
    }

    private int getFixValueType(ExtendedPropertyDefinition definition) {
        return definition.getRequiredType() == PropertyType.UNDEFINED ? PropertyType.STRING : definition.getRequiredType();
    }

    private Value createFixValue(JCRNodeWrapper target, String value, int type) throws RepositoryException {
        final ValueFactory valueFactory = target.getSession().getValueFactory();
        switch (type) {
            case PropertyType.BINARY:
                throw new ValueFormatException("A binary value can't be typed: upload the file in the content editor instead");
            case PropertyType.BOOLEAN:
                // The value factory reads any other string as false
                if (!StringUtils.equalsIgnoreCase(value, "true") && !StringUtils.equalsIgnoreCase(value, "false")) {
                    throw new ValueFormatException(String.format("Invalid boolean %s, expected true or false", value));
                }
                return valueFactory.createValue(Boolean.parseBoolean(value.toLowerCase(Locale.ROOT)));
            case PropertyType.DATE:
                return valueFactory.createValue(parseDate(value));
            case PropertyType.REFERENCE:
            case PropertyType.WEAKREFERENCE:
                // A reference is typed as the path or the identifier of the referenced node, which has to exist
                try {
                    final JCRNodeWrapper referenced = value.startsWith("/") ? target.getSession().getNode(value) : target.getSession().getNodeByIdentifier(value);
                    return valueFactory.createValue(referenced.getIdentifier(), type);
                } catch (ItemNotFoundException | PathNotFoundException e) {
                    throw new ValueFormatException(String.format("No node %s in the workspace %s", value, target.getSession().getWorkspace().getName()));
                }
            default:
                return valueFactory.createValue(value, type);
        }
    }

    private Calendar parseDate(String value) throws ValueFormatException {
        try {
            return GregorianCalendar.from(ZonedDateTime.parse(value, DateTimeFormatter.ISO_DATE_TIME));
        } catch (DateTimeParseException ignored) {
        }
        try {
            return GregorianCalendar.from(LocalDateTime.parse(value).atZone(ZoneId.systemDefault()));
        } catch (DateTimeParseException ignored) {
        }
        try {
            return GregorianCalendar.from(LocalDate.parse(value).atStartOfDay(ZoneId.systemDefault()));
        } catch (DateTimeParseException ignored) {
        }
        throw new ValueFormatException(String.format("Invalid date %s, expected an ISO 8601 date such as 2026-01-31 or 2026-01-31T12:00", value));
    }
}
