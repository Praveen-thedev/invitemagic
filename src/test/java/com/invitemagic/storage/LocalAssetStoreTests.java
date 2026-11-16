package com.invitemagic.storage;

import com.invitemagic.TestAssets;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;
import static org.junit.jupiter.api.Assertions.*;

class LocalAssetStoreTests {
    @TempDir Path temp;
    static AssetStorageProperties policy(Path root,Path legacy,boolean apply){return new AssetStorageProperties("local",root.toString(),legacy.toString(),null,true,false,20971520,10000000,0,0,100,5000,5,apply,apply);}
    private LocalAssetStore store(Path root)throws IOException{return new LocalAssetStore(policy(root,root,false),new SimpleMeterRegistry());}
    private Path source(String name,byte[] bytes)throws IOException{return Files.write(temp.resolve(name),bytes);}
    @Test void pngAndPdfRoundTripWithImmutableIdempotentMetadata()throws Exception {
        var registry=new SimpleMeterRegistry();try{
            var store=new LocalAssetStore(policy(temp.resolve("root"),temp,false),registry);String version=UUID.randomUUID().toString();
            for(var kind:AssetKind.values()){
                byte[] bytes=kind==AssetKind.PNG?TestAssets.oldPng():TestAssets.oldPdf();Path source=source(kind.name(),bytes);String key=AssetKey.of(version,kind);
                var metadata=store.putImmutable(key,source,kind);assertEquals(kind.contentType(),metadata.contentType());assertEquals(bytes.length,metadata.length());assertEquals(AssetContent.sha256(bytes),metadata.sha256());
                assertEquals(metadata,store.putImmutable(key,source,kind));assertEquals(metadata,store.stat(key));
                try(var input=store.open(key,metadata)){assertArrayEquals(bytes,input.readAllBytes());}
            }
            String png=AssetKey.of(version,AssetKind.PNG);
            assertThrows(IOException.class,()->store.putImmutable(png,source("different",TestAssets.newPng()),AssetKind.PNG));
            try(var input=store.open(png)){assertArrayEquals(TestAssets.oldPng(),input.readAllBytes());}
            store.close();
        }finally{registry.close();}
    }
    @Test void traversalAbsoluteDriveUncEncodedAndAlternateStreamKeysAreRejectedWithoutWrites()throws Exception {
        Path root=temp.resolve("root");var store=store(root);long before;try(var paths=Files.walk(root)){before=paths.count();}
        for(String bad:List.of("", "../outside", "/tmp/card.png", "C:/private/card.png", "C:\\private\\card.png", "\\\\server\\share\\card.png", "invitations/../card.png", "invitations/%2e%2e/card.png", "invitations//card.png", "invitations/"+UUID.randomUUID()+"/card.png:secret", "invitations/"+UUID.randomUUID()+"/../card.png"))
            assertThrows(IOException.class,()->store.open(bad),bad);
        assertFalse(store.exists(AssetKey.of(UUID.randomUUID().toString(),AssetKind.PNG)));
        try(var paths=Files.walk(root)){assertEquals(before,paths.count(),"Read failures must not create version directories");}
    }
    @Test void corruptOrMissingContentIsNotServed()throws Exception {
        Path root=temp.resolve("root");var store=store(root);String key=AssetKey.of(UUID.randomUUID().toString(),AssetKind.PNG);
        store.putImmutable(key,source("source",TestAssets.oldPng()),AssetKind.PNG);
        Files.write(root.resolve(key),new byte[]{1,2,3});assertThrows(IOException.class,()->store.stat(key));
        assertThrows(IOException.class,()->store.putImmutable(key,source("restore",TestAssets.oldPng()),AssetKind.PNG));
    }
    @Test void rejectedInputCannotLeavePublishedObjects()throws Exception {
        Path root=temp.resolve("root");var store=store(root);String key=AssetKey.of(UUID.randomUUID().toString(),AssetKind.PNG);
        assertThrows(IOException.class,()->store.putImmutable(key,source("invalid",new byte[]{1}),AssetKind.PNG));
        assertFalse(Files.exists(root.resolve(key)));
    }
    @Test void readHandlesPinVersionsUntilCloseAndCanCloseOnAnotherThread()throws Exception {
        Path root=temp.resolve("root");var store=store(root);String version=UUID.randomUUID().toString();
        store.putImmutable(AssetKey.of(version,AssetKind.PNG),source("png",TestAssets.oldPng()),AssetKind.PNG);
        store.putImmutable(AssetKey.of(version,AssetKind.PDF),source("pdf",TestAssets.oldPdf()),AssetKind.PDF);
        var stream=store.open(AssetKey.of(version,AssetKind.PNG));assertEquals("IN_FLIGHT_HOLD",store.deleteVersion(version).outcome());
        try(var pool=Executors.newSingleThreadExecutor()){pool.submit(()->{stream.close();return null;}).get();}
        var deleted=store.deleteVersion(version);assertEquals("DELETED",deleted.outcome());assertEquals(TestAssets.oldPng().length+TestAssets.oldPdf().length,deleted.bytes());
        assertThrows(IOException.class,()->store.open(AssetKey.of(version,AssetKind.PNG)));
        assertThrows(IOException.class,()->store.putImmutable(AssetKey.of(version,AssetKind.PNG),source("again",TestAssets.oldPng()),AssetKind.PNG));
    }
    @Test void strictDeploymentRejectsRelativeAndUnprovisionedRoots()throws Exception {
        var relative=policy(Path.of("relative-not-a-volume"),temp,false);
        assertThrows(IOException.class,()->new LocalAssetStore(relative,new SimpleMeterRegistry()));
        var missing=new AssetStorageProperties("local",temp.resolve("not-provisioned").toString(),temp.toString(),null,true,true,20971520,10000000,0,0,100,5000,5,false,false);
        assertThrows(IOException.class,()->new LocalAssetStore(missing,new SimpleMeterRegistry()));assertFalse(Files.exists(temp.resolve("not-provisioned")));
    }
    @Test void legacyRestoreMapsOnlyTheApprovedOriginalPrefix()throws Exception {
        Path restored=Files.createDirectory(temp.resolve("restored"));
        Files.write(restored.resolve("card.png"),TestAssets.oldPng());
        var p=new AssetStorageProperties("local",restored.toString(),restored.toString(),"D:/old-persistent/invitations",true,true,20971520,10000000,0,86400,100,5000,5,false,false);
        var resolver=new LegacyAssetResolver(p);
        assertArrayEquals(TestAssets.oldPng(),resolver.read("d:\\old-persistent\\invitations\\card.png",AssetKind.PNG));
        for(String bad:List.of("D:/old-persistent/invitations-other/card.png","D:/old-persistent/invitations/../card.png","D:/old-persistent/invitations/%2e%2e/card.png","C:/private/card.png"))
            assertThrows(IOException.class,()->resolver.read(bad,AssetKind.PNG));
    }
    @Test void symlinkEscapeIsRejected()throws Exception {
        Path root=temp.resolve("root");var store=store(root);Path outside=Files.createDirectory(temp.resolve("outside"));String version=UUID.randomUUID().toString();
        try{Files.createSymbolicLink(root.resolve("invitations").resolve(version),outside);}
        catch(FileSystemException|UnsupportedOperationException unsupported){Assumptions.abort("OS does not permit unprivileged symlinks");}
        assertThrows(IOException.class,()->store.putImmutable(AssetKey.of(version,AssetKind.PNG),source("image",TestAssets.oldPng()),AssetKind.PNG));
        try(var paths=Files.list(outside)){assertEquals(0,paths.count());}
    }
}
