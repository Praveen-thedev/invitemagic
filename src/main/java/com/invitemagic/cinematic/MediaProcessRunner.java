package com.invitemagic.cinematic;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import org.springframework.stereotype.Component;

@Component
final class MediaProcessRunner {
    private static final int STDOUT_MAX=256*1024;
    private static final int STDERR_MAX=16*1024;

    record Output(int exit,String stdout) {}

    Output run(Path binary,List<String> arguments,Path directory,Runnable guard,IntConsumer progress) throws IOException {
        var command=new ArrayList<String>(arguments.size()+1);
        command.add(binary.toString());
        command.addAll(arguments);
        var builder=new ProcessBuilder(command);
        if(directory!=null) builder.directory(directory.toFile());
        // No application credentials or media configuration are needed by these binaries.
        var environment=builder.environment();
        environment.keySet().removeIf(key->!key.equalsIgnoreCase("SystemRoot") && !key.equalsIgnoreCase("WINDIR"));
        var process=builder.start();
        var stdout=new Pipe(process.getInputStream(),STDOUT_MAX,progress);
        var stderr=new Pipe(process.getErrorStream(),STDERR_MAX,null);
        Thread output=Thread.startVirtualThread(stdout);
        Thread errors=Thread.startVirtualThread(stderr);
        try {
            process.getOutputStream().close();
            while(!process.waitFor(200,TimeUnit.MILLISECONDS)) guard.run();
            output.join(3000);
            errors.join(3000);
            if(output.isAlive() || errors.isAlive()) throw new IOException("Media pipe did not close");
            if(progress==null && stdout.overflow) throw new IOException("Media output exceeded inspection bounds");
            return new Output(process.exitValue(),stdout.text());
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new VideoStopped();
        } finally {
            terminate(process);
            output.interrupt();
            errors.interrupt();
        }
    }

    private static void terminate(Process process) {
        var descendants=process.descendants().toList();
        descendants.forEach(ProcessHandle::destroyForcibly);
        if(process.isAlive()) process.destroyForcibly();
        boolean interrupted=Thread.interrupted();
        try {
            if(process.isAlive()) process.waitFor(3,TimeUnit.SECONDS);
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);
            for(var child:descendants) {
                if(child.isAlive()) {
                    long left=until-System.nanoTime();
                    if(left<=0) break;
                    try { child.onExit().get(left,TimeUnit.NANOSECONDS); }
                    catch(java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException ignored) { break; }
                }
            }
        } catch(InterruptedException e) { interrupted=true; }
        finally { if(interrupted) Thread.currentThread().interrupt(); }
    }

    private static final class Pipe implements Runnable {
        private final InputStream input;
        private final int limit;
        private final IntConsumer progress;
        private final ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        private final StringBuilder line=new StringBuilder();
        private boolean overflow;

        Pipe(InputStream input,int limit,IntConsumer progress) { this.input=input;this.limit=limit;this.progress=progress; }

        @Override public void run() {
            try(input) {
                byte[] chunk=new byte[4096];
                for(int read;(read=input.read(chunk))!=-1;) {
                    int length=Math.min(read,limit-bytes.size());
                    bytes.write(chunk,0,length);
                    overflow |= read>length;
                    if(progress!=null) {
                        for(int index=0;index<read;index++) progressByte(chunk[index]);
                    }
                }
            } catch(IOException ignored) {
                // Process exit or cancellation closes its end of the pipe.
            }
        }

        String text() { return bytes.toString(StandardCharsets.UTF_8); }

        private void progressByte(byte value) {
            if(value=='\n') {
                if(line.length()<=40 && line.toString().matches("frame=[0-9]{1,8}")) {
                    progress.accept(Integer.parseInt(line.substring(6)));
                }
                line.setLength(0);
            } else if(value!='\r' && line.length()<=40) {
                line.append((char)value);
            }
        }
    }
}
