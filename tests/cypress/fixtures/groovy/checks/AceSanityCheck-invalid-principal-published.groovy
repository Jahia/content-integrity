// Fixture of AceSanityCheck on a published node whose ACL holds an ACE for a user which does not exist: the node is
// published with its corrupted ACL, so the live workspace holds the same invalid principal. The fix of INVALID_PRINCIPAL
// must remove the roles in default, then publish the ACL, so the published copies of the roles go too.
// Under /sites/SITEKEY/contents/ace-invalid-principal-published.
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
if (contents.hasNode("ace-invalid-principal-published")) contents.getNode("ace-invalid-principal-published").remove()
def node = contents.addNode("ace-invalid-principal-published", "jnt:contentFolder")
session.save()

// A role granted to a real user creates the ACL of the node, and the ACE of the unknown principal is written with the
// Jackrabbit node below it, below the Jahia validation which refuses an unknown principal
node.changeRoles("u:root", ["reader": "GRANT"])
session.save()
JCRObservationManager.setAllEventListenersDisabled(true)
try {
    def ace = node.getRealNode().getNode("j:acl").addNode("GRANT_u_ci-user-published-which-does-not-exist", "jnt:ace")
    ace.setProperty("j:principal", "u:ci-user-published-which-does-not-exist")
    ace.setProperty("j:aceType", "GRANT")
    ace.setProperty("j:roles", ["reader"] as String[])
    ace.setProperty("j:protected", false)
    ace.getSession().save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}

// publishByMainId publishes the node with its ACL: the live workspace holds the invalid principal too
JCRPublicationService.getInstance().publishByMainId(node.getIdentifier(), "default", "live", null, true, null)
JcrSessionFilter.endRequest()
