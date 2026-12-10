// Fixtures of the MCP tools, under /sites/SITEKEY/contents:
// - mcp-visible/inconsistent-lock and mcp-hidden/inconsistent-lock: two INCONSISTENT_LOCK errors of LockSanityCheck. The
//   folder mcp-hidden does not inherit the rights of the site, so only root can read its node.
// - three users, each with a server role on / and the role editor on the site, to read its content:
//   ci-SITEKEY-operator holds the permissions to read the results and run the scans, ci-SITEKEY-fixer those to fix the
//   errors as well, and ci-SITEKEY-mcponly holds the permission of the tools but not the one of the module.
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.usermanager.JahiaUserManagerService

import javax.jcr.Value

JcrSessionFilter.endRequest()
def session = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getCurrentSystemSession("default", Locale.ENGLISH, null)
def contents = session.getNode("/sites/SITEKEY/contents")
["mcp-visible", "mcp-hidden"].each { name ->
    if (contents.hasNode(name)) contents.getNode(name).remove()
    def folder = contents.addNode(name, "jnt:contentFolder")
    folder.addNode("inconsistent-lock", "jnt:text").setProperty("text", "Inconsistent lock")
}
session.save()
contents.getNode("mcp-hidden").setAclInheritanceBreak(true)
session.save()

JCRObservationManager.setAllEventListenersDisabled(true)
try {
    ["mcp-visible", "mcp-hidden"].each { name ->
        contents.getNode(name + "/inconsistent-lock").getRealNode().setProperty("j:lockTypes", ["root:user"] as String[])
    }
    session.save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}

// The permission mcp of mcp-server gates its servlet. The other permissions are mandatory
def findPermission = { name ->
    def query = session.getWorkspace().getQueryManager().createQuery("select * from [jnt:permission] where localname() = '" + name + "'", "JCR-SQL2")
    def it = query.execute().getNodes()
    if (!it.hasNext()) {
        if (name == "mcp") return null
        throw new IllegalStateException("Permission not found: " + name)
    }
    return it.nextNode()
}
def users = BundleUtils.getOsgiService(JahiaUserManagerService.class, null)
[
        "operator": ["mcp", "contentIntegrityMcp", "adminContentIntegrity"],
        "fixer"   : ["mcp", "contentIntegrityMcp", "contentIntegrityMcpFix", "adminContentIntegrity", "adminContentIntegrityFix"],
        "mcponly" : ["mcp", "contentIntegrityMcp"]
].each { profile, names ->
    def roleName = "ci-SITEKEY-" + profile
    def roles = session.getNode("/roles")
    if (roles.hasNode(roleName)) roles.getNode(roleName).remove()
    def permissions = names.collect { [it, findPermission(it)] }.findAll { it[1] != null }
    def role = roles.addNode(roleName, "jnt:role")
    role.setProperty("j:roleGroup", "server-role")
    role.setProperty("j:privilegedAccess", true)
    role.setProperty("j:permissions", permissions.collect { session.getValueFactory().createValue(it[1], true) } as Value[])
    role.setProperty("j:permissionNames", permissions.collect { it[0] } as String[])
    def userName = "ci-SITEKEY-" + profile
    if (users.lookupUser(userName, session) == null) users.createUser(userName, userName + "-Pwd1!", new java.util.Properties(), session)
    session.save()
    session.getNode("/").changeRoles("u:" + userName, [(roleName): "GRANT"])
    session.getNode("/sites/SITEKEY").changeRoles("u:" + userName, ["editor": "GRANT"])
    session.save()
}
JcrSessionFilter.endRequest()
