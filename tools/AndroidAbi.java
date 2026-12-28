import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.jetbrains.kotlin.abi.tools.AbiFilters;
import org.jetbrains.kotlin.abi.tools.AbiToolsFactory;

/** Run in a separate JVM so the ABI tooling never joins the app or Gradle plugin classpath. */
class AndroidAbi {
    public static void main(String[] args) throws Exception {
        var abi = ServiceLoader.load(AbiToolsFactory.class).findFirst().orElseThrow().get();
        for (String module : args) {
            Path base = Path.of(module);
            Path out = base.resolve("build/abi-android");
            Files.createDirectories(out);
            List<File> classes = new ArrayList<>();
            boolean androidOnly = module.equals("tilemap-mbtiles") || module.equals("tilemap-location");
            String artifact = module + (androidOnly ? "-release.aar" : ".aar");
            try (ZipFile aar = new ZipFile(base.resolve("build/outputs/aar/" + artifact).toFile());
                 var jar = new ZipInputStream(aar.getInputStream(aar.getEntry("classes.jar")))) {
                for (ZipEntry e; (e = jar.getNextEntry()) != null; ) {
                    if (!e.getName().endsWith(".class")) continue;
                    Path file = out.resolve("classes/" + e.getName()).normalize();
                    if (!file.startsWith(out.resolve("classes"))) throw new IOException(e.getName());
                    Files.createDirectories(file.getParent());
                    Files.copy(jar, file, StandardCopyOption.REPLACE_EXISTING);
                    classes.add(file.toFile());
                }
            }
            var dump = new StringBuilder();
            abi.printJvmDump(dump, classes, AbiFilters.Companion.getEMPTY());
            String actual = dump.toString().replace("\r\n", "\n");
            Path report = out.resolve(module + ".api");
            Files.writeString(report, actual);
            var baseline = base.resolve((androidOnly ? "api/android/" : "api/desktop/") + module + ".api");
            String expected = Files.readString(baseline).replace("\r\n", "\n");
            String required = module.equals("tilemap-location") ? " fun rememberAndroidLocation (" :
                androidOnly ? " fun rememberMbTiles (" : module.equals("tilemap-roads") ? " fun rememberRoads-" :
                module.equals("tilemap-editor") ? " fun LineEditorMap (" : " fun TileMap (";
            if (!actual.contains(required) || !actual.equals(expected))
                throw new IllegalStateException("Unexpected Android ABI, compare " + report + " with " + baseline);
            for (String prefix : List.of("dev/tilemap/internal/engine/", "ovh/plrapps/", "io/ktor/", "okhttp3/", "org/jetbrains/skia/", "example/editor/"))
                if (actual.contains(prefix)) throw new IllegalStateException("Implementation type exposed: " + prefix);
            System.out.println(module + ": AAR matches checked JVM ABI (" + classes.size() + " class files)");
        }
    }
}
