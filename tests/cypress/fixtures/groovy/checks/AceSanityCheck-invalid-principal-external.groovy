// Fixture of AceSanityCheck on external entries whose principal does not exist. The roles of an external entry come from
// its sources (j:sourceAce): the fix of INVALID_PRINCIPAL removes them from the sources, and the ACL listener then
// removes the external entry. Under /sites/SITEKEY/contents, each node holds a source, and the site ACL the external entry:
// - ace-external-invalid-principal: the source grants editor to the same unknown user as the external entry, as the
//   ACL listener leaves them once the user is deleted
// - ace-external-orphan: the source grants its role to another principal than the external entry, which the ACL
//   listener never creates: the fix can not remove the roles of the external entry, and fails
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRSessionFactory

import javax.jcr.PropertyType
import javax.jcr.Value

JcrSessionFilter.endRequest()
def session = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getCurrentSystemSession("default", null, null)
def contents = session.getNode("/sites/SITEKEY/contents")

// A role granted to a real user creates the ACL of the node
def nodeWithAcl = { String name ->
    if (contents.hasNode(name)) contents.getNode(name).remove()
    def node = contents.addNode(name, "jnt:contentFolder")
    session.save()
    node.changeRoles("u:root", ["reader": "GRANT"])
    session.save()
    return node.getRealNode()
}
def validated = nodeWithAcl("ace-external-invalid-principal")
def orphan = nodeWithAcl("ace-external-orphan")

// The entries of the unknown principals are written with the Jackrabbit nodes, below the Jahia validation which
// refuses an unknown principal, and with the listeners disabled, which would rewrite the external entries
JCRObservationManager.setAllEventListenersDisabled(true)
try {
    def realSession = validated.getSession()
    def siteAcl = realSession.getNode("/sites/SITEKEY/j:acl")
    def values = realSession.getValueFactory()
    def entry = { parent, String name, String type, String principal, String role ->
        if (parent.hasNode(name)) parent.getNode(name).remove()
        def ace = parent.addNode(name, type)
        ace.setProperty("j:principal", principal)
        ace.setProperty("j:aceType", "GRANT")
        ace.setProperty("j:roles", [role] as String[])
        ace.setProperty("j:protected", false)
        return ace
    }
    def external = { String username, source ->
        def ace = entry(siteAcl, "REFeditor_currentSite-access_u_" + username, "jnt:externalAce", "u:" + username, "editor")
        ace.setProperty("j:externalPermissionsName", "currentSite-access")
        ace.setProperty("j:sourceAce", [values.createValue(source.getIdentifier(), PropertyType.WEAKREFERENCE)] as Value[])
    }

    def source = entry(validated.getNode("j:acl"), "GRANT_u_ci-external-which-does-not-exist", "jnt:ace",
            "u:ci-external-which-does-not-exist", "editor")
    external("ci-external-which-does-not-exist", source)
    external("ci-external-orphan-which-does-not-exist", orphan.getNode("j:acl/GRANT_u_root"))
    realSession.save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}
JcrSessionFilter.endRequest()
