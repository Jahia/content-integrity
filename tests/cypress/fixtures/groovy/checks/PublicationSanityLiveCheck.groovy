// Fixtures of PublicationSanityLiveCheck, under /sites/SITEKEY/contents/publication-live
// - NO_DEFAULT_NODE: a published node, deleted from the default workspace only
// - NO_DEFAULT_NODE on a path used in default by another node (path-taken-in-default), whose fix fails and tells why
// - NO_DEFAULT_NODE on a node whose type is registered for a module which is not installed (ghost-type), whose fix fails
//   and tells why, instead of copying the node to default, as well as on its translation node, whose publication would
//   copy the node too
// For the fix of all the errors, which fixes NO_DEFAULT_NODE after the other errors of live:
// - fix-all-broken-ref: NO_DEFAULT_NODE on a node whose reference is broken in live (BROKEN_REF), which the copy would
//   bring to default
// - fix-all-ghost-type: NO_DEFAULT_NODE on a node of a ghost type, which the fix of GHOST_NODE_TYPE deletes once the type
//   is configured
// - UNEXPECTED_UGC: a published node, flagged as UGC (j:originWS=live) in live
// - INCONSISTENT_UGC: a published node, without j:originWS in live
// Once the deep comparison of the published nodes is configured:
// - MISSING_PROP_LIVE: a property removed in live
// - MISSING_PROP_DEFAULT: a property added in live
// - DIFFERENT_PROP_VAL: a property whose value is changed in live
// - DIFFERENT_MIXINS: a mixin added in live
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRPublicationService
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.content.JCRStoreService
import org.jahia.services.content.nodetypes.NodeTypeRegistry
import org.jahia.services.usermanager.JahiaUserManagerService
import org.springframework.core.io.ByteArrayResource

final String FOLDER = "/sites/SITEKEY/contents/publication-live"

def factory = BundleUtils.getOsgiService(JCRSessionFactory.class, null)
def withoutListeners = { Closure c ->
    JCRObservationManager.setAllEventListenersDisabled(true)
    try {
        c.call()
    } finally {
        JCRObservationManager.setAllEventListenersDisabled(false)
    }
}
def removeEverywhere = { String path ->
    ["live", "default"].each { workspace ->
        def session = factory.getCurrentSystemSession(workspace, null, null)
        if (session.nodeExists(path)) withoutListeners {
            def real = session.getNode(path).getRealNode()
            def realSession = real.getSession()
            real.remove()
            realSession.save()
        }
    }
}
def publish = { String uuid ->
    def user = factory.getCurrentUser()
    factory.setCurrentUser(BundleUtils.getOsgiService(JahiaUserManagerService.class, null).lookupRootUser().getJahiaUser())
    try {
        BundleUtils.getOsgiService(JCRPublicationService.class, null).publishByMainId(uuid, "default", "live", null, true, null)
    } finally {
        factory.setCurrentUser(user)
    }
}

JcrSessionFilter.endRequest()
removeEverywhere(FOLDER)
// A type registered for a module which is not installed is a ghost type for UndeclaredNodeTypesCheck
final String GHOST_SYSTEM_ID = "content-integrity-tests-live-orphan"
BundleUtils.getOsgiService(NodeTypeRegistry.class, null).addDefinitionsFile(new ByteArrayResource(
        "<jnt = 'http://www.jahia.org/jahia/nt/1.0'>\n<jmix = 'http://www.jahia.org/jahia/mix/1.0'>\n[jnt:ciTestLiveGhost] > jnt:content, jmix:droppableContent\n - title (string) i18n\n".getBytes("UTF-8")) {
    String getFilename() { GHOST_SYSTEM_ID + ".cnd" }
}, GHOST_SYSTEM_ID)
BundleUtils.getOsgiService(JCRStoreService.class, null).deployDefinitions(GHOST_SYSTEM_ID)
def session = factory.getCurrentSystemSession("default", Locale.ENGLISH, null)
def folder = session.getNode("/sites/SITEKEY/contents").addNode("publication-live", "jnt:contentFolder")
["no-default-node", "path-taken-in-default", "unexpected-ugc", "inconsistent-ugc", "different-mixins"].each { folder.addNode(it, "jnt:contentFolder") }
folder.addNode("ghost-type", "jnt:ciTestLiveGhost").setProperty("title", "Ghost")
folder.addNode("fix-all-ghost-type", "jnt:ciTestLiveGhost").setProperty("title", "Ghost to delete")
def target = folder.addNode("target", "jnt:text")
target.setProperty("text", "Referenced in default")
folder.addNode("other-target", "jnt:text").setProperty("text", "Referenced in live")
folder.addNode("missing-property-live", "jnt:contentReference").setProperty("j:node", target)
folder.addNode("missing-property-default", "jnt:contentReference")
folder.addNode("different-property-value", "jnt:contentReference").setProperty("j:node", target)
folder.addNode("fix-all-broken-ref", "jnt:contentReference").setProperty("j:node", target)
session.save()
publish(folder.getIdentifier())

JcrSessionFilter.endRequest()
withoutListeners {
    def realDefault = factory.getCurrentSystemSession("default", null, null).getNode(FOLDER).getRealNode()
    realDefault.getNode("no-default-node").remove()
    realDefault.getNode("path-taken-in-default").remove()
    realDefault.getNode("ghost-type").remove()
    realDefault.getNode("fix-all-ghost-type").remove()
    realDefault.getNode("fix-all-broken-ref").remove()
    realDefault.getSession().save()
    realDefault.addNode("path-taken-in-default", "jnt:contentFolder")
    realDefault.getSession().save()

    def realLive = factory.getCurrentSystemSession("live", null, null).getNode(FOLDER).getRealNode()
    realLive.getNode("unexpected-ugc").setProperty("j:originWS", "live")
    realLive.getNode("inconsistent-ugc").getProperty("j:originWS").remove()
    def otherTarget = realLive.getNode("other-target")
    realLive.getNode("missing-property-live").getProperty("j:node").remove()
    realLive.getNode("missing-property-default").setProperty("j:node", otherTarget)
    realLive.getNode("different-property-value").setProperty("j:node", otherTarget)
    realLive.getNode("different-mixins").addMixin("jmix:tagged")
    realLive.getNode("fix-all-broken-ref").setProperty("j:node", realLive.getSession().getValueFactory()
            .createValue("0c1e57ed-0000-4000-8000-0000000000d1", javax.jcr.PropertyType.WEAKREFERENCE))
    realLive.getSession().save()
}
JcrSessionFilter.endRequest()
