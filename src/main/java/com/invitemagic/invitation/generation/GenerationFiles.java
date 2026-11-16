package com.invitemagic.invitation.generation;

import com.invitemagic.rendering.InvitationRenderer;
import org.apache.pdfbox.Loader;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import javax.imageio.ImageIO;
import java.io.IOException;
import java.nio.file.*;
import java.util.UUID;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

/** Attempts are unpublished directories until a complete pair is validated and moved to a unique ready directory. */
@Component
public class GenerationFiles {
    public record Pair(Path png,Path pdf) {}
    private final Path configuredRoot;
    private final GenerationProperties limits;
    public GenerationFiles(@Value("${app.assets.root:${app.storage.location}}") String root,GenerationProperties limits) {
        configuredRoot=Path.of(root).toAbsolutePath().normalize(); this.limits=limits;
    }
    public Path root() throws IOException { Files.createDirectories(configuredRoot); return configuredRoot.toRealPath(); }
    public static String versionOf(Path directory){
        String name=directory.getFileName().toString();
        if(!name.matches("generation-[1-9][0-9]*-[0-9a-f-]{36}\\.ready"))throw new IllegalArgumentException("Invalid generation version directory");
        return UUID.fromString(name.substring(name.length()-42,name.length()-6)).toString();
    }
    private Path directory(Long id,String token,String extension) throws IOException {
        if (id==null || id<=0 || token==null || !UUID.fromString(token).toString().equals(token)) throw new IOException("Invalid attempt identity");
        return root().resolve("generation-"+id+"-"+token+extension);
    }
    public Path stage(Long id,String token) throws IOException {
        if (Files.getFileStore(root()).getUsableSpace()<limits.minFreeBytes()) throw new IOException("Insufficient generation storage capacity");
        Path stage=directory(id,token,".stage");
        Files.createDirectory(stage); // never overwrite/reuse an earlier attempt
        return stage;
    }
    public Pair validate(Long id,Path directory,InvitationRenderer.GeneratedFiles files) throws IOException {
        Path root=root();
        if (!directory.toAbsolutePath().normalize().getParent().equals(root)
                || !Files.isDirectory(directory,NOFOLLOW_LINKS) || Files.isSymbolicLink(directory)) throw new IOException("Invalid staging directory");
        Path png=checked(directory.resolve("invitation-"+id+".png"),files.png());
        Path pdf=checked(directory.resolve("invitation-"+id+".pdf"),files.pdf());
        try (var input=ImageIO.createImageInputStream(png.toFile())) {
            if (input==null) throw new IOException("Invalid PNG");
            var readers=ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Invalid PNG");
            var reader=readers.next();
            try {
                reader.setInput(input);
                if (!reader.getFormatName().equalsIgnoreCase("png") || (long)reader.getWidth(0)*reader.getHeight(0)>limits.maxPixels()) throw new IOException("Invalid PNG dimensions");
                var image=reader.read(0); if (image==null) throw new IOException("Invalid PNG"); image.flush();
            } finally { reader.dispose(); }
        }
        try (var document=Loader.loadPDF(pdf.toFile())) {
            if (document.getNumberOfPages()!=1) throw new IOException("Invalid PDF page count");
        }
        return new Pair(png,pdf);
    }
    private Path checked(Path expected,Path actual) throws IOException {
        if (actual==null || !expected.equals(actual.toAbsolutePath().normalize())
                || !Files.isRegularFile(expected,NOFOLLOW_LINKS) || Files.isSymbolicLink(expected)
                || Files.size(expected)==0 || Files.size(expected)>limits.maxFileBytes()) throw new IOException("Invalid generated file");
        return expected;
    }
    public Pair ready(Long id,String token,Path stage) throws IOException {
        if (!stage.equals(directory(id,token,".stage"))) throw new IOException("Invalid attempt directory");
        Path destination=directory(id,token,".ready");
        if (Files.exists(destination,NOFOLLOW_LINKS)) throw new IOException("Attempt is already published");
        try { Files.move(stage,destination,StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException e) { Files.move(stage,destination); }
        return validateReady(id,token);
    }
    public Pair validateReady(Long id,String token) throws IOException {
        Path ready=directory(id,token,".ready");
        return validate(id,ready,new InvitationRenderer.GeneratedFiles(ready.resolve("invitation-"+id+".png"),ready.resolve("invitation-"+id+".pdf")));
    }
}
