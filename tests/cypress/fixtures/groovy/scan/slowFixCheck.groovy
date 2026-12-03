// Registers CiSlowFixCheck, a check which finds an error CI_SLOW_FIX on every node it scans, and whose fix waits before it
// succeeds, so that a fix of all the errors lasts long enough to be followed, or to be running while another fix is sent.
// The delay, in ms, replaces the token passed by the test. The scanned subtree, /sites/systemsite/contents/ci-slow-fix, is
// created with a fixed number of nodes, so that the fix lasts as long whatever the content of the instance. The fix
// changes nothing: the next scan finds the errors again. scan/slowFixCheck-cleanup.groovy unregisters the check and
// removes the subtree. The check is a proxy of the interfaces, built from the class loader of the module: the module does
// not export its classes to the scripts.
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.jahia.bin.filters.jcr.JcrSessionFilter
import org.jahia.osgi.BundleUtils
import org.jahia.services.content.JCRSessionFactory

final int SCANNED_NODES = 20
JcrSessionFilter.endRequest()
def session = BundleUtils.getOsgiService(JCRSessionFactory.class, null).getCurrentSystemSession("default", null, null)
def site = session.getNode("/sites/systemsite")
def contents = site.hasNode("contents") ? site.getNode("contents") : site.addNode("contents", "jnt:contentList")
if (contents.hasNode("ci-slow-fix")) contents.getNode("ci-slow-fix").remove()
def root = contents.addNode("ci-slow-fix", "jnt:contentFolder")
(1..SCANNED_NODES - 1).each { root.addNode("node-" + it, "jnt:contentFolder") }
session.save()

def service = BundleUtils.getOsgiService("org.jahia.modules.contentintegrity.api.ContentIntegrityService", null)
def existing = service.getContentIntegrityCheck("CiSlowFixCheck")
if (existing != null) service.unregisterIntegrityCheck(existing)

def classLoader = service.getClass().getClassLoader()
def checkClass = classLoader.loadClass("org.jahia.modules.contentintegrity.api.ContentIntegrityCheck")
def fixClass = classLoader.loadClass("org.jahia.modules.contentintegrity.api.ContentIntegrityCheck\$SupportsIntegrityErrorFix")
def errorClass = classLoader.loadClass("org.jahia.modules.contentintegrity.services.ContentIntegrityErrorImpl")
def errorListClass = classLoader.loadClass("org.jahia.modules.contentintegrity.services.ContentIntegrityErrorListImpl")
// Blocking the XML import: the errors are displayed with the default filters of the results
def errorType = classLoader.loadClass("org.jahia.modules.contentintegrity.services.ContentIntegrityErrorTypeImpl")
        .getConstructor(String, boolean).newInstance("CI_SLOW_FIX", true)
        .setDefaultMessage("Error of the tests, whose fix waits")
long delay = Long.parseLong("DELAY")
def handler = { proxy, method, args ->
    switch (method.name) {
        case "getId": case "getName": case "toString": case "toFullString": return "CiSlowFixCheck"
        case "hashCode": return System.identityHashCode(proxy)
        case "equals": return proxy.is(args[0])
        case "isValid": case "isEnabled": case "canRun": case "areConditionsMatched": case "areConditionsReachable": case "isFixable": return true
        case "getPriority": return 1000f
        case "getOwnTime": return 0L
        case "checkIntegrityBeforeChildren":
            return errorListClass.createSingleError(errorClass.createError(args[0], (String) null, errorType, (String) null, proxy))
        case "fixError":
            Thread.sleep(delay)
            return true
        default: return null
    }
} as InvocationHandler
def check = Proxy.newProxyInstance(classLoader, [checkClass, fixClass] as Class[], handler)
service.registerIntegrityCheck(check)
