// Fixtures of PropertyDefinitionsSanityCheck on a live translation which is not published anymore, under
// /sites/SITEKEY/contents/property-definitions-unpublished
// The node is published, then its English translation is unpublished and corrupted in live: j:published=false
// hides the translation from the regular API (JCRNodeWrapperImpl.getI18N), while the scan reads the raw
// translation node and raises the error. The fix of the error used to fail with ItemNotFoundException.
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRPublicationService
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.usermanager.JahiaUserManagerService

JcrSessionFilter.endRequest()
def factory = BundleUtils.getOsgiService(JCRSessionFactory.class, null)
// The publication service checks the permissions of the current user
factory.setCurrentUser(BundleUtils.getOsgiService(JahiaUserManagerService.class, null).lookupRootUser().getJahiaUser())
def session = factory.getCurrentUserSession("default", Locale.ENGLISH)
def contents = session.getNode("/sites/SITEKEY/contents")
if (contents.hasNode("property-definitions-unpublished")) contents.getNode("property-definitions-unpublished").remove()
def folder = contents.addNode("property-definitions-unpublished", "jnt:contentFolder")
def text = folder.addNode("undeclared-on-unpublished-translation", "jnt:text")
text.setProperty("text", "Its English translation is not published anymore")
session.save()

// publishByMainId publishes the node with its translation, which a publication of the node alone leaves in default
JCRPublicationService.getInstance().publishByMainId(text.getIdentifier(), "default", "live", null, true, null)

JCRObservationManager.setAllEventListenersDisabled(true)
try {
    def translation = factory.getCurrentUserSession("live", Locale.ENGLISH)
            .getNodeByIdentifier(text.identifier).getRealNode().getNode("j:translation_en")
    translation.setProperty("j:unpublishedUndeclared", "A property which no type declares")
    translation.setProperty("j:published", false)
    translation.getSession().save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}
JcrSessionFilter.endRequest()
