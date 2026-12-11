package android.content.res;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** Synthetic asset only: never loads account-bearing production asset contents. */
public final class AssetManager {
    private final String capyTemplate;
    public AssetManager(String capyTemplate) { this.capyTemplate = capyTemplate; }
    public InputStream open(String name) throws IOException {
        if (!"capy_prefs.json".equals(name)) throw new IOException("Unexpected asset in backup contract");
        return new ByteArrayInputStream(capyTemplate.getBytes(StandardCharsets.UTF_8));
    }
}
