package android.util;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/** Host persistence adapter. Android crash recovery/power loss is outside this contract. */
public final class AtomicFile {
    private final File base;
    private final File stage;
    public AtomicFile(File base) { this.base = base; this.stage = new File(base + ".new"); }
    public byte[] readFully() throws IOException { return Files.readAllBytes(base.toPath()); }
    public FileOutputStream startWrite() throws IOException {
        Files.createDirectories(base.toPath().getParent());
        return new FileOutputStream(stage);
    }
    public void finishWrite(FileOutputStream out) {
        try {
            out.close();
            Files.move(stage.toPath(), base.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException ex) { throw new IllegalStateException("Host persistence failed", ex); }
    }
    public void failWrite(FileOutputStream out) {
        try { out.close(); Files.deleteIfExists(stage.toPath()); }
        catch (IOException ex) { throw new IllegalStateException("Host staging cleanup failed", ex); }
    }
}
