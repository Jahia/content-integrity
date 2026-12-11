// Fixtures of UnreadablePublicationStatusCheck, under /sites/SITEKEY/contents/unreadable-publication-status
// - UNREADABLE_PUBLICATION_STATUS: in live, a translation node in German, a language which is not active on the site, on a
//   node deleted from default (deleted-in-default): the publication service reads the live node in German
// - translated-in-inactive-language: the same German translation on a node which exists in default, which the publication
//   service does not read in live: not reported
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRPublicationService
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.usermanager.JahiaUserManagerService

JcrSessionFilter.endRequest()
// A previous run may have published the fixtures: they are removed from both workspaces
["live", "default"].each { workspace ->
    def previous = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getCurrentSystemSession(workspace, null, null)
    if (previous.nodeExists("/sites/SITEKEY/contents/unreadable-publication-status")) {
        JCRObservationManager.setAllEventListenersDisabled(true)
        try {
            def real = previous.getNode("/sites/SITEKEY/contents/unreadable-publication-status").getRealNode()
            def realSession = real.getSession()
            real.remove()
            realSession.save()
        } finally {
            JCRObservationManager.setAllEventListenersDisabled(false)
        }
    }
}
def session = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getCurrentSystemSession("default", Locale.ENGLISH, null)
def contents = session.getNode("/sites/SITEKEY/contents")
def folder = contents.addNode("unreadable-publication-status", "jnt:contentFolder")
folder.addNode("translated-in-inactive-language", "jnt:text").setProperty("text", "English")
folder.addNode("translated-in-active-language", "jnt:text").setProperty("text", "English")
folder.addNode("deleted-in-default", "jnt:text").setProperty("text", "English")
session.save()
def factory = BundleUtils.getOsgiService(JCRSessionFactory.class, null)
def user = factory.getCurrentUser()
factory.setCurrentUser(BundleUtils.getOsgiService(JahiaUserManagerService.class, null).lookupRootUser().getJahiaUser())
try {
    BundleUtils.getOsgiService(JCRPublicationService.class, null).publishByMainId(folder.getIdentifier(), "default", "live", null, true, null)
} finally {
    factory.setCurrentUser(user)
}

JCRObservationManager.setAllEventListenersDisabled(true)
try {
    def live = factory.getCurrentSystemSession("live", null, null)
    ["translated-in-inactive-language", "deleted-in-default"].each { name ->
        def text = live.getNode(folder.getPath() + "/" + name).getRealNode()
        def translation = text.addNode("j:translation_de", "jnt:translation")
        translation.setProperty("jcr:language", "de")
        translation.setProperty("text", "Deutsch")
        text.getSession().save()
    }
    def deleted = factory.getCurrentSystemSession("default", null, null).getNode(folder.getPath() + "/deleted-in-default").getRealNode()
    def defaultSession = deleted.getSession()
    deleted.remove()
    defaultSession.save()
} finally {
    JCRObservationManager.setAllEventListenersDisabled(false)
}
JcrSessionFilter.endRequest()
