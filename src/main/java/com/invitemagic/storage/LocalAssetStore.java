package com.invitemagic.storage;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PreDestroy;
import org.slf4j.*;
import org.springframework.stereotype.Component;
import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.*;

/** Trusted private persistent root. Immutable objects + forced metadata/data; no controller deletion API. */
@Component
public class LocalAssetStore implements InvitationAssetStore {
    private static final Logger log=LoggerFactory.getLogger(LocalAssetStore.class);
    private final Path root;
    private final AssetStorageProperties policy;
    private final MeterRegistry metrics;
    private final StampedLock[] stripes=new StampedLock[128];
    private final Map<String,ReadLease> readers=new ConcurrentHashMap<>();
    private static final class ReadLease {
        final FileChannel channel;final FileLock lock;int count=1;
        ReadLease(FileChannel channel,FileLock lock){this.channel=channel;this.lock=lock;}
    }
    public LocalAssetStore(AssetStorageProperties policy,MeterRegistry metrics)throws IOException {
        this.policy=policy;this.metrics=metrics;
        if(!policy.adapter().equals("local"))throw new IOException("Unsupported asset adapter; configure local storage");
        Path requested=Path.of(policy.root());
        if(policy.requireAbsoluteRoot()&&!requested.isAbsolute())throw new IOException("Configure an absolute persistent app.assets.root");
        if(!requested.isAbsolute())log.warn("event=development_relative_asset_root configureAbsoluteRootForDeployment=true");
        requested=requested.toAbsolutePath().normalize();
        if(policy.requireExistingRoot()&&!Files.isDirectory(requested,LinkOption.NOFOLLOW_LINKS))throw new IOException("Persistent asset root must be provisioned first");
        Files.createDirectories(requested);rejectLinks(requested);root=requested.toRealPath();
        if(!Files.isReadable(root)||!Files.isWritable(root))throw new IOException("Asset root must be readable and writable");
        Files.createDirectories(root.resolve("invitations"));rejectLinks(root.resolve("invitations"));
        syncDirectory(root);
        for(int i=0;i<stripes.length;i++)stripes[i]=new StampedLock();
        metrics.gauge("invitemagic.storage.usable.bytes",root,p->{try{return Files.getFileStore(p).getUsableSpace();}catch(IOException e){return -1;}});
    }
    public Path root(){return root;}
    private Path photo(UUID id) throws IOException {
        Path dir=root.resolve("couple-photos");
        Files.createDirectories(dir);
        guardDirectory(dir);
        Path file=dir.resolve(id+".jpg");
        rejectLinks(file);
        return file;
    }
    @Override public void putPhoto(UUID id,byte[] jpeg) throws IOException {
        if(jpeg.length<1 || jpeg.length>2*1024*1024) throw new IOException("Photo exceeds storage bounds");
        durableWrite(photo(id),jpeg);
    }
    @Override public byte[] readPhoto(UUID id) throws IOException {
        try(var stream=Files.newInputStream(photo(id),LinkOption.NOFOLLOW_LINKS)) {
            byte[] bytes=stream.readNBytes(2*1024*1024+1);
            if(bytes.length<1 || bytes.length>2*1024*1024) throw new IOException("Photo exceeds storage bounds");
            return bytes;
        }
    }
    @Override public void removePhoto(UUID id) throws IOException {
        Path path=photo(id);
        if(Files.deleteIfExists(path)) syncDirectory(path.getParent());
    }
    private StampedLock stripe(String version){return stripes[(version.hashCode()&Integer.MAX_VALUE)%stripes.length];}
    static void rejectLinks(Path path)throws IOException {
        Path current=path.getRoot();
        for(Path part:path){current=current.resolve(part);if(Files.isSymbolicLink(current))throw new IOException("Symbolic links are not allowed");}
    }
    private Path file(AssetKey key)throws IOException {
        Path path=root.resolve(key.value());guardDirectory(path.getParent());
        if(Files.isSymbolicLink(path))throw new IOException("Symbolic links are not allowed");
        return path;
    }
    private void guardDirectory(Path directory)throws IOException {
        rejectLinks(directory);Path real=directory.toRealPath();
        if(!real.startsWith(root)||!real.equals(directory.toAbsolutePath().normalize()))throw new IOException("Asset directory escapes canonical root");
    }
    private Path lockFile(String version)throws IOException {
        Path dir=root.resolve("invitations").resolve(version);Files.createDirectories(dir);guardDirectory(dir);syncDirectory(dir.getParent());
        Path lock=dir.resolve(".lease");if(Files.isSymbolicLink(lock))throw new IOException("Invalid lease file");return lock;
    }
    private FileChannel leaseChannel(String version)throws IOException{return FileChannel.open(lockFile(version),StandardOpenOption.CREATE,StandardOpenOption.READ,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);}
    private AssetMetadata metadata(AssetKey key)throws IOException {
        Path manifest=file(key).resolveSibling("card."+key.kind().extension()+".meta");rejectLinks(manifest);
        if(Files.size(manifest)>1024)throw new IOException("Invalid asset metadata");
        var p=new Properties();try(var in=Files.newInputStream(manifest,LinkOption.NOFOLLOW_LINKS)){p.load(in);}
        try{
            long size=Long.parseLong(p.getProperty("length"));String digest=p.getProperty("sha256");
            if(size<=0||size>policy.maxFileBytes()||digest==null||!digest.matches("[0-9a-f]{64}")||!key.version().equals(p.getProperty("version"))||!key.kind().name().equals(p.getProperty("kind"))||!key.kind().contentType().equals(p.getProperty("contentType")))throw new IOException("Invalid asset metadata");
            return new AssetMetadata(key.value(),key.version(),key.kind(),size,digest);
        }catch(RuntimeException e){throw new IOException("Invalid asset metadata",e);}
    }
    private void durableWrite(Path path,byte[] bytes)throws IOException {
        Path temporary=path.resolveSibling(".upload-"+UUID.randomUUID());
        try(var channel=FileChannel.open(temporary,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)){
            ByteBuffer buffer=ByteBuffer.wrap(bytes);while(buffer.hasRemaining())channel.write(buffer);channel.force(true);
        }
        // The version lock serializes cooperating writers; never replace an immutable destination.
        if(Files.exists(path,LinkOption.NOFOLLOW_LINKS))throw new FileAlreadyExistsException("Asset destination already exists");
        try{Files.move(temporary,path,StandardCopyOption.ATOMIC_MOVE);}catch(AtomicMoveNotSupportedException e){Files.move(temporary,path);}
        syncDirectory(path.getParent());
    }
    private void syncDirectory(Path directory){
        try(var channel=FileChannel.open(directory,StandardOpenOption.READ)){channel.force(true);}
        catch(IOException|UnsupportedOperationException e){metrics.counter("invitemagic.storage.directory.force.unsupported").increment();}
    }
    @Override public AssetMetadata putImmutable(String value,Path source,AssetKind kind)throws IOException {
        AssetKey key=AssetKey.parse(value);if(key.kind()!=kind)throw new IOException("Asset kind mismatch");
        byte[] bytes=AssetContent.read(source,policy.maxFileBytes());AssetContent.validate(bytes,kind,policy.maxPixels());
        var expected=new AssetMetadata(value,key.version(),kind,bytes.length,AssetContent.sha256(bytes));
        var local=stripe(key.version());long stamp=local.writeLock();
        try(var channel=leaseChannel(key.version());var lease=channel.lock()){
            Path path=file(key);
            if(Files.exists(path.getParent().resolve(".deleted"),LinkOption.NOFOLLOW_LINKS))throw new IOException("Asset version was deleted");
            if(Files.exists(path,LinkOption.NOFOLLOW_LINKS)){
                byte[] existing=AssetContent.read(path,policy.maxFileBytes());
                if(!AssetContent.sha256(existing).equals(expected.sha256()))throw new IOException("Immutable asset content conflict");
            }else durableWrite(path,bytes);
            Path manifest=path.resolveSibling("card."+kind.extension()+".meta");
            if(Files.exists(manifest,LinkOption.NOFOLLOW_LINKS)){
                if(!metadata(key).equals(expected))throw new IOException("Immutable asset metadata conflict");
            }else{
                var p=new Properties();p.setProperty("version",key.version());p.setProperty("kind",kind.name());p.setProperty("contentType",kind.contentType());p.setProperty("length",Long.toString(bytes.length));p.setProperty("sha256",expected.sha256());
                try(var out=new ByteArrayOutputStream()){p.store(out,"InviteMagic immutable asset v1");durableWrite(manifest,out.toByteArray());}
            }
            metrics.counter("invitemagic.storage.put.success").increment();return expected;
        }finally{local.unlockWrite(stamp);}
    }
    private synchronized void pin(String version)throws IOException {
        var existing=readers.get(version);if(existing!=null){existing.count++;return;}
        Path path=root.resolve("invitations").resolve(version).resolve(".lease");guardDirectory(path.getParent());rejectLinks(path);
        var channel=FileChannel.open(path,StandardOpenOption.READ,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS);
        try{readers.put(version,new ReadLease(channel,channel.lock(0,Long.MAX_VALUE,true)));}
        catch(IOException|RuntimeException e){channel.close();throw e;}
    }
    private synchronized void unpin(String version)throws IOException {
        var lease=readers.get(version);if(lease==null)return;
        if(--lease.count==0){readers.remove(version);try{lease.lock.close();}finally{lease.channel.close();}}
    }
    @Override public InputStream open(String value)throws IOException {
        return open(value,null);
    }
    @Override public InputStream open(String value,AssetMetadata expected)throws IOException {
        AssetKey key=AssetKey.parse(value);var local=stripe(key.version());long stamp=local.readLock();FileChannel channel=null;boolean pinned=false;
        try{
            pin(key.version());pinned=true;
            var meta=metadata(key);if(expected!=null&&!meta.equals(expected))throw new IOException("Asset metadata mismatch");
            channel=FileChannel.open(file(key),StandardOpenOption.READ,LinkOption.NOFOLLOW_LINKS);
            if(channel.size()!=meta.length())throw new IOException("Asset size mismatch");
            MessageDigest digest;try{digest=MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
            ByteBuffer buffer=ByteBuffer.allocate(8192);while(channel.read(buffer)>0){buffer.flip();digest.update(buffer);buffer.clear();}
            if(!HexFormat.of().formatHex(digest.digest()).equals(meta.sha256())){metrics.counter("invitemagic.storage.checksum.mismatch").increment();throw new IOException("Asset checksum mismatch");}
            channel.position(0);var input=Channels.newInputStream(channel);
            return new FilterInputStream(input){boolean closed;
                @Override public synchronized void close()throws IOException {if(closed)return;closed=true;try{super.close();}finally{try{unpin(key.version());}finally{local.unlockRead(stamp);}}}
            };
        }catch(IOException|RuntimeException e){
            try{if(channel!=null)channel.close();}catch(IOException closing){e.addSuppressed(closing);}
            try{if(pinned)unpin(key.version());}catch(IOException closing){e.addSuppressed(closing);}
            finally{local.unlockRead(stamp);}
            metrics.counter("invitemagic.storage.read.failed").increment();throw e;
        }
    }
    @Override public AssetMetadata stat(String value)throws IOException {
        AssetKey key=AssetKey.parse(value);try(var input=open(value)){return metadata(key);}
    }
    /** Local compatibility only; HTTP routes use a verified, pinned stream instead. */
    public Path verifiedPath(String value)throws IOException{stat(value);return file(AssetKey.parse(value));}
    // Package-private privileged maintenance; only StorageRetention invokes this after a durable tombstone.
    record Deletion(String outcome,long bytes){}
    Deletion deleteVersion(String version)throws IOException {
        UUID.fromString(version);var local=stripe(version);long stamp=local.tryWriteLock();if(stamp==0)return new Deletion("IN_FLIGHT_HOLD",0);
        try(var channel=leaseChannel(version)){
            FileLock lease;try{lease=channel.tryLock();}catch(OverlappingFileLockException busy){return new Deletion("IN_FLIGHT_HOLD",0);}
            if(lease==null)return new Deletion("IN_FLIGHT_HOLD",0);
            try(lease){Path dir=lockFile(version).getParent();
                Path tombstone=dir.resolve(".deleted");if(!Files.exists(tombstone,LinkOption.NOFOLLOW_LINKS))durableWrite(tombstone,new byte[]{1});
                long reclaimed=0;
                for(String name:List.of("card.png","card.pdf","card.png.meta","card.pdf.meta")){
                    try{
                        Path file=dir.resolve(name);rejectLinks(file);long bytes=Files.exists(file,LinkOption.NOFOLLOW_LINKS)&&!name.endsWith(".meta")?Files.size(file):0;
                        if(Files.deleteIfExists(file))reclaimed+=bytes;
                    }catch(IOException e){return new Deletion("DELETE_ERROR",reclaimed);}
                }
                syncDirectory(dir);return new Deletion("DELETED",reclaimed);
            }
        }finally{local.unlockWrite(stamp);}
    }
    @PreDestroy synchronized void close()throws IOException{for(var lease:readers.values()){lease.lock.close();lease.channel.close();}readers.clear();}
}
