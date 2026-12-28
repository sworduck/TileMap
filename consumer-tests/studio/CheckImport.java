package tilemap.study;

import com.android.tools.idea.gradle.project.sync.GradleSyncState;
import com.intellij.openapi.application.ReadAction;
import com.intellij.openapi.module.ModuleManager;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.project.ProjectManager;
import com.intellij.openapi.roots.ModuleRootManager;
import com.intellij.openapi.roots.LibraryOrderEntry;
import com.intellij.openapi.roots.OrderRootType;
import com.intellij.warmup.ProjectIndexesWarmupSupport;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import kotlin.Unit;

/** Loaded only by the isolated command-line Android Studio warmup for this test. */
public final class CheckImport implements ProjectIndexesWarmupSupport {
    @Override public CompletableFuture<Unit> warmAdditionalIndexes() {
        return CompletableFuture.supplyAsync(() -> {
            Project[] all = ProjectManager.getInstance().getOpenProjects();
            if (all.length != 1) throw new IllegalStateException("Use a separate IDE profile");
            Project project = all[0];
            GradleSyncState state = GradleSyncState.getInstance(project);
            System.out.println("TileMapStudio waiting for Android Gradle sync");
            for (int i = 0; i < 360; i++) {
                if (!state.isSyncInProgress() && state.getLastSyncFinishedTimeStamp() > 0) break;
                try { Thread.sleep(500); } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(ex);
                }
            }
            System.out.println("TileMapStudio syncFinished=" + state.getLastSyncFinishedTimeStamp() +
                " inProgress=" + state.isSyncInProgress() + " failed=" + state.lastSyncFailed());
            if (state.isSyncInProgress() || state.lastSyncFailed() || state.getLastSyncFinishedTimeStamp() <= 0)
                throw new IllegalStateException("Incomplete Gradle sync");
            ReadAction.run(() -> {
                var found = new TreeSet<String>();
                for (var module : ModuleManager.getInstance(project).getModules()) {
                    for (var item : ModuleRootManager.getInstance(module).getOrderEntries()) {
                        if (item instanceof LibraryOrderEntry lib && lib.getLibraryName() != null
                                && lib.getLibraryName().contains("dev.tilemap:")) {
                            int classes = lib.getFiles(OrderRootType.CLASSES).length;
                            int sources = lib.getFiles(OrderRootType.SOURCES).length;
                            found.add("TileMapStudio " + module.getName() + " " + lib.getLibraryName() +
                                " classes=" + classes + " sources=" + sources);
                        }
                    }
                }
                found.forEach(System.out::println);
                if (found.isEmpty()) throw new IllegalStateException("Missing Android libraries");
            });
            return Unit.INSTANCE;
        });
    }
}
