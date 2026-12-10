// Removes a translation of a node, in the default workspace: an error which carries this locale can neither be read to
// prepare its fix, nor be fixed, while its node still exists. NODEPATH names the node, LOCALE the language of the
// translation to remove.
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.usermanager.JahiaUserManagerService

JcrSessionFilter.endRequest()
def factory = BundleUtils.getOsgiService(JCRSessionFactory.class, null)
factory.setCurrentUser(BundleUtils.getOsgiService(JahiaUserManagerService.class, null).lookupRootUser().getJahiaUser())
def session = factory.getCurrentUserSession("default", null)
def node = session.getNode("NODEPATH")
JCRObservationManager.setAllEventListenersDisabled(true)
try {
    node.getRealNode().getNode("j:translation_" + "LOCALE").remove()
    node.getRealNode().getSession().save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}
JcrSessionFilter.endRequest()
