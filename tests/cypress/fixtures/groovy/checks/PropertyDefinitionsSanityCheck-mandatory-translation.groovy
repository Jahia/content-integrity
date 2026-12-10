// Fixture of PropertyDefinitionsSanityCheck on a node type whose mandatory property is internationalized: its French
// translation is created without the property, so the error of EMPTY_MANDATORY_PROPERTY carries the locale fr, and its
// fix takes a typed value. Under /sites/SITEKEY/contents/property-definitions-mandatory-translation.
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.content.JCRStoreService
import org.jahia.services.content.nodetypes.NodeTypeRegistry
import org.jahia.services.usermanager.JahiaUserManagerService
import org.springframework.core.io.ByteArrayResource

final String SYSTEM_ID = "content-integrity-tests-property-definitions-mandatory-i18n"
final String HEADER = "<jnt = 'http://www.jahia.org/jahia/nt/1.0'>\n<jmix = 'http://www.jahia.org/jahia/mix/1.0'>\n"

JcrSessionFilter.endRequest()
def factory = BundleUtils.getOsgiService(JCRSessionFactory.class, null)
factory.setCurrentUser(BundleUtils.getOsgiService(JahiaUserManagerService.class, null).lookupRootUser().getJahiaUser())

def registry = BundleUtils.getOsgiService(NodeTypeRegistry.class, null)
try {
    BundleUtils.getOsgiService(JCRStoreService.class, null).undeployDefinitions(SYSTEM_ID)
} catch (ignored) {
}
registry.unregisterNodeTypes(SYSTEM_ID)
registry.addDefinitionsFile(new ByteArrayResource((HEADER + "[jnt:ciTestMandatoryI18n] > jnt:content, jmix:droppableContent\n - ciTestMandatory (string) mandatory i18n\n").getBytes("UTF-8")) {
    String getFilename() { SYSTEM_ID + ".cnd" }
}, SYSTEM_ID)
BundleUtils.getOsgiService(JCRStoreService.class, null).deployDefinitions(SYSTEM_ID)

// The node holds its mandatory property in both languages, and the French value is then removed below the Jahia
// validation: the French translation exists without the mandatory property
def session = factory.getCurrentUserSession("default", Locale.ENGLISH)
def contents = session.getNode("/sites/SITEKEY/contents")
if (contents.hasNode("property-definitions-mandatory-translation")) contents.getNode("property-definitions-mandatory-translation").remove()
def folder = contents.addNode("property-definitions-mandatory-translation", "jnt:contentFolder")
def node = folder.addNode("mandatory-i18n", "jnt:ciTestMandatoryI18n")
node.setProperty("ciTestMandatory", "Its English value")
session.save()
factory.getCurrentUserSession("default", Locale.FRENCH).getNodeByIdentifier(node.getIdentifier())
        .setProperty("ciTestMandatory", "Sa valeur française")
session.save()
JCRObservationManager.setAllEventListenersDisabled(true)
try {
    node.getRealNode().getNode("j:translation_fr").getProperty("ciTestMandatory").remove()
    node.getRealNode().getSession().save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}
JcrSessionFilter.endRequest()
