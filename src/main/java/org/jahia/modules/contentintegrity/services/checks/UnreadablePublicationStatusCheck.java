package org.jahia.modules.contentintegrity.services.checks;

import org.jahia.modules.contentintegrity.api.AbstractContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.ContentIntegrityCheck;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorList;
import org.jahia.modules.contentintegrity.api.ContentIntegrityErrorType;
import org.jahia.modules.contentintegrity.api.JCRUtils;
import org.jahia.services.content.JCRNodeWrapper;
import org.jahia.services.content.JCRSessionWrapper;
import org.osgi.service.component.annotations.Component;

import javax.jcr.ItemNotFoundException;
import javax.jcr.Node;
import javax.jcr.NodeIterator;
import javax.jcr.RepositoryException;

import static org.jahia.modules.contentintegrity.api.Constants.EDIT_WORKSPACE;
import static org.jahia.modules.contentintegrity.api.Constants.JAHIA_MIX_I18N;
import static org.jahia.modules.contentintegrity.api.Constants.TRANSLATION_NODE_PREFIX;

@Component(service = ContentIntegrityCheck.class, immediate = true, property = {
        ContentIntegrityCheck.ExecutionCondition.APPLY_ON_NT + "=" + JAHIA_MIX_I18N
})
public class UnreadablePublicationStatusCheck extends AbstractContentIntegrityCheck {

    public static final ContentIntegrityErrorType UNREADABLE_PUBLICATION_STATUS =
            createErrorType("UNREADABLE_PUBLICATION_STATUS",
                    "Issue when reading workflow and delete status of node");

    @Override
    public ContentIntegrityErrorList checkIntegrityBeforeChildren(JCRNodeWrapper node) {
        try {
            final ContentIntegrityErrorList errors = createEmptyErrorsList();
            final String nodeId = node.getIdentifier();
            // The publication service reads a live node in a language only when the node does not exist in default
            // (ComplexPublicationServiceImpl.convert, status DELETED). Otherwise, a live node which can't be read in a
            // language is the regular state of Jahia: translation unpublished, language not active in live, visibility
            // conditions, missing mandatory property in a mandatory language.
            if (JCRUtils.isInLiveWorkspace(node) && JCRUtils.nodeExists(nodeId, JCRUtils.getSystemSession(EDIT_WORKSPACE, false))) {
                return errors;
            }
            final NodeIterator translationNodes = node.getNodes(TRANSLATION_NODE_PREFIX + "*");

            while (translationNodes.hasNext()) {
                final Node translationNode = translationNodes.nextNode();
                final String locale = JCRUtils.getTranslationNodeLocale(translationNode);
                if (locale == null) continue;

                final JCRSessionWrapper localizedSession = JCRUtils.getSystemSession(node.getSession(), locale);
                if (localizedSession == null) continue;

                try {
                    localizedSession.getNodeByIdentifier(nodeId);
                } catch (ItemNotFoundException e) {
                    errors.addError(createError(node, locale, UNREADABLE_PUBLICATION_STATUS)
                            .addExtraInfo("locale", locale, true));
                }
            }

            return errors;
        } catch (RepositoryException e) {
            return createSingleError(createFrameworkError(node, e));
        }
    }
}
