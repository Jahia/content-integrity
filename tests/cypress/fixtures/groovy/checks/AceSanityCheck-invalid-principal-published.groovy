// Fixture of AceSanityCheck on published nodes whose ACL holds an ACE for a user which does not exist: each node is
// published with its corrupted ACL, so the live workspace holds the same invalid principal. The fix of INVALID_PRINCIPAL
// must remove the roles in default, then publish the ACL, so the published copies of the roles go too.
// Under /sites/SITEKEY/contents:
// - ace-invalid-principal-published: fixed from default
// - ace-invalid-principal-live-first: fixed from live, while default still holds the invalid principal
// - ace-invalid-principal-default-fixed: the ACE removed in default only after the publication, as the fix of 4.1.0 left
//   it, which did not publish the ACL: live alone holds the invalid principal
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRPublicationService
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.usermanager.JahiaUserManagerService

final String PRINCIPAL = "ci-user-published-which-does-not-exist"

JcrSessionFilter.endRequest()
def factory = BundleUtils.getOsgiService(JCRSessionFactory.class, null)
// The publication service checks the permissions of the current user
factory.setCurrentUser(BundleUtils.getOsgiService(JahiaUserManagerService.class, null).lookupRootUser().getJahiaUser())
def session = factory.getCurrentUserSession("default", Locale.ENGLISH)
def contents = session.getNode("/sites/SITEKEY/contents")

def publishedNode = { String name ->
    if (contents.hasNode(name)) contents.getNode(name).remove()
    def node = contents.addNode(name, "jnt:contentFolder")
    session.save()

    // A role granted to a real user creates the ACL of the node, and the ACE of the unknown principal is written with the
    // Jackrabbit node below it, below the Jahia validation which refuses an unknown principal
    node.changeRoles("u:root", ["reader": "GRANT"])
    session.save()
    JCRObservationManager.setAllEventListenersDisabled(true)
    try {
        def ace = node.getRealNode().getNode("j:acl").addNode("GRANT_u_" + PRINCIPAL, "jnt:ace")
        ace.setProperty("j:principal", "u:" + PRINCIPAL)
        ace.setProperty("j:aceType", "GRANT")
        ace.setProperty("j:roles", ["reader"] as String[])
        ace.setProperty("j:protected", false)
        ace.getSession().save()
    } finally {
        JCRObservationManager.setAllEventListenersDisabled(false)
    }

    // publishByMainId publishes the node with its ACL: the live workspace holds the invalid principal too
    JCRPublicationService.getInstance().publishByMainId(node.getIdentifier(), "default", "live", null, true, null)
    return node
}

publishedNode("ace-invalid-principal-published")
publishedNode("ace-invalid-principal-live-first")
def defaultFixed = publishedNode("ace-invalid-principal-default-fixed")
JCRObservationManager.setAllEventListenersDisabled(true)
try {
    def ace = defaultFixed.getRealNode().getNode("j:acl/GRANT_u_" + PRINCIPAL)
    def realSession = ace.getSession()
    ace.remove()
    realSession.save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}
JcrSessionFilter.endRequest()
