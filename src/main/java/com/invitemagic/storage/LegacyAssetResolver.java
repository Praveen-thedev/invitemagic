package com.invitemagic.storage;

import org.springframework.stereotype.Component;
import java.io.IOException;
import java.nio.file.*;
import java.util.Locale;

/** Approved original prefix -> current legacy read root. Never rewrites historic DB paths. */
@Component
public class LegacyAssetResolver {
    private final Path readRoot;
    private final String original;
    private final boolean windows;
    private final AssetStorageProperties policy;
    public LegacyAssetResolver(AssetStorageProperties policy)throws IOException {
        this.policy=policy;readRoot=Path.of(policy.legacyRoot()).toAbsolutePath().normalize();
        if(policy.requireAbsoluteRoot()&&!Path.of(policy.legacyRoot()).isAbsolute())throw new IOException("Configure absolute legacy read root");
        if(policy.requireExistingRoot()&&!Files.isDirectory(readRoot,LinkOption.NOFOLLOW_LINKS))throw new IOException("Provision the legacy read root before startup");
        if (policy.requireExistingRoot()) {
            LocalAssetStore.rejectLinks(readRoot);
            if (!Files.isReadable(readRoot)) throw new IOException("Legacy read root must be readable");
        }
        String configured=policy.legacyOriginalRoot();
        original=(configured==null||configured.isBlank()?readRoot.toString():configured).replace('\\','/').replaceAll("/+$","");
        windows=original.matches("^[A-Za-z]:/.*");
        if(original.isBlank()||original.matches("^[A-Za-z]:$")||(!windows&&!original.startsWith("/")))throw new IOException("Legacy original root must be an explicit directory prefix");
    }
    public Path path(String stored)throws IOException {
        if(stored==null||stored.isBlank()||stored.length()>500||stored.indexOf('\0')>=0)throw new IOException("Invalid legacy reference");
        String normalized=stored.replace('\\','/');String prefix=original+"/";
        if(!(windows?normalized.toLowerCase(Locale.ROOT).startsWith(prefix.toLowerCase(Locale.ROOT)):normalized.startsWith(prefix)))throw new IOException("Legacy reference outside approved original root");
        String relative=normalized.substring(prefix.length());
        for(String part:relative.split("/",-1))if(part.isBlank()||part.equals(".")||part.equals("..")||part.contains(":")||part.contains("%"))throw new IOException("Invalid legacy reference");
        Path root=readRoot.toRealPath(),path=root.resolve(relative).normalize();
        if(!path.startsWith(root))throw new IOException("Legacy path escapes root");LocalAssetStore.rejectLinks(path);
        if(!path.toRealPath().startsWith(root))throw new IOException("Legacy path escapes canonical root");
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))throw new NoSuchFileException("Legacy file unavailable");
        return path;
    }
    public byte[] read(String stored,AssetKind kind)throws IOException {
        byte[] bytes=AssetContent.read(path(stored),policy.maxFileBytes());AssetContent.validate(bytes,kind,policy.maxPixels());return bytes;
    }
}
