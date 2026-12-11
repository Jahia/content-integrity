// Fixtures of PropertyDefinitionsSanityCheck, under /sites/SITEKEY/contents/property-definitions and /mounts/ci-tests-validation
// The values are written with the Jackrabbit node, below the Jahia validation which refuses them
// - EMPTY_MANDATORY_PROPERTY: jnt:frame without its mandatory width
// - INVALID_VALUE_TYPE / INVALID_MULTI_VALUE_STATUS / INVALID_VALUE_CONSTRAINT / UNDECLARED_PROPERTY: values written with a definition,
//   which is then replaced by an incompatible one (Jackrabbit refuses to write such values)
// - INVALID_VALUE_CONSTRAINT on a multiple property: the second of three values, on the node invalid-choices
// - INVALID_VALUE_TYPE which converts as it is: the number 6 stored for a string definition, on the node convertible-value
// - UNDECLARED_PROPERTY in a translation: the property width of a jnt:frame, which is not internationalized, written in its
//   English translation node, which Jackrabbit accepts through the residual definitions of jnt:translation (non-i18n-in-translation)
// - INVALID_NODE_VALIDATION: a jnt:vfsMountPoint without j:rootPath, which MountPointAvailabilityValidator requires
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRObservationManager
import org.jahia.services.content.JCRSessionFactory
import org.jahia.services.content.JCRStoreService
import org.jahia.services.content.nodetypes.NodeTypeRegistry
import org.springframework.core.io.ByteArrayResource

final String SYSTEM_ID = "content-integrity-tests-property-definitions"
final String HEADER = "<jnt = 'http://www.jahia.org/jahia/nt/1.0'>\n<jmix = 'http://www.jahia.org/jahia/mix/1.0'>\n"

def registry = BundleUtils.getOsgiService(NodeTypeRegistry.class, null)
def register = { String cnd ->
    try {
        BundleUtils.getOsgiService(JCRStoreService.class, null).undeployDefinitions(SYSTEM_ID)
    } catch (ignored) {
    }
    registry.unregisterNodeTypes(SYSTEM_ID)
    registry.addDefinitionsFile(new ByteArrayResource((HEADER + cnd).getBytes("UTF-8")) {
        String getFilename() { SYSTEM_ID + ".cnd" }
    }, SYSTEM_ID)
    BundleUtils.getOsgiService(JCRStoreService.class, null).deployDefinitions(SYSTEM_ID)
}
def withoutListeners = { Closure c ->
    JCRObservationManager.setAllEventListenersDisabled(true)
    try {
        c.call()
    } finally {
        JCRObservationManager.setAllEventListenersDisabled(false)
    }
}

JcrSessionFilter.endRequest()
def session = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getCurrentSystemSession("default", Locale.ENGLISH, null)
def contents = session.getNode("/sites/SITEKEY/contents")
if (contents.hasNode("property-definitions")) contents.getNode("property-definitions").remove()
def folder = contents.addNode("property-definitions", "jnt:contentFolder")
def frame = folder.addNode("missing-mandatory", "jnt:frame")
frame.setProperty("width", 640L)
frame.setProperty("height", 480L)
register("""
[jnt:ciTestTypedValues] > jnt:content, jmix:droppableContent
 - ciTestNumber (string)
 - ciTestList (string)
 - ciTestChoice (string)
 - ciTestRemoved (string)
 - ciTestChoices (string) multiple
 - ciTestBlocks (long)
""")
def typed = folder.addNode("invalid-values", "jnt:ciTestTypedValues")
typed.setProperty("ciTestNumber", "not a number")
typed.setProperty("ciTestList", "single value")
typed.setProperty("ciTestChoice", "not-a-choice")
typed.setProperty("ciTestRemoved", "removed from the definition")
def choices = folder.addNode("invalid-choices", "jnt:ciTestTypedValues")
choices.setProperty("ciTestChoices", ["first", "not-a-choice", "second"] as String[])
folder.addNode("convertible-value", "jnt:ciTestTypedValues").setProperty("ciTestBlocks", 6L)
session.save()

def translatedFrame = folder.addNode("non-i18n-in-translation", "jnt:frame")
translatedFrame.setProperty("width", 640L)
translatedFrame.setProperty("height", 480L)
session.save()

withoutListeners {
    def realFrame = frame.getRealNode()
    realFrame.getProperty("width").remove()
    realFrame.getSession().save()
    def realTranslated = translatedFrame.getRealNode()
    def translation = realTranslated.hasNode("j:translation_en") ? realTranslated.getNode("j:translation_en") : realTranslated.addNode("j:translation_en", "jnt:translation")
    translation.setProperty("jcr:language", "en")
    translation.setProperty("width", 320L)
    realTranslated.getSession().save()
}

// The definition changes: the values written with the previous one don't match it anymore
register("""
[jnt:ciTestTypedValues] > jnt:content, jmix:droppableContent
 - ciTestNumber (long)
 - ciTestList (string) multiple
 - ciTestChoice (string) < 'first', 'second'
 - ciTestChoices (string) multiple < 'first', 'second'
 - ciTestBlocks (string) < '3', '6', '9'
""")

// The validator applies to the mount points, which live under /mounts
def mounts = session.getNode("/mounts")
if (mounts.hasNode("ci-tests-validation")) {
    withoutListeners {
        def real = mounts.getNode("ci-tests-validation").getRealNode()
        real.remove()
        real.getSession().save()
    }
}
withoutListeners {
    def realMounts = mounts.getRealNode()
    def mountPoint = realMounts.addNode("ci-tests-validation", "jnt:vfsMountPoint")
    mountPoint.setProperty("j:rootPath", "/tmp/content-integrity-tests")
    realMounts.getSession().save()
    mountPoint.getProperty("j:rootPath").remove()
    realMounts.getSession().save()
}
JcrSessionFilter.endRequest()
