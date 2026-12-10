// Removes the lock types of a node, in the default workspace, with the listeners disabled: its token stays, as on a
// node whose lost lock lost its type since the scan. NODEPATH names the node.
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.usermanager.JahiaUserManagerService

JcrSessionFilter.endRequest()
def factory = BundleUtils.getOsgiService(JCRSessionFactory.class, null)
factory.setCurrentUser(BundleUtils.getOsgiService(JahiaUserManagerService.class, null).lookupRootUser().getJahiaUser())
def node = factory.getCurrentUserSession("default", null).getNode("NODEPATH")
JCRObservationManager.setAllEventListenersDisabled(true)
try {
    node.getRealNode().getProperty("j:lockTypes").remove()
    node.getRealNode().getSession().save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}
JcrSessionFilter.endRequest()
