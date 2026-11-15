package com.invitemagic.invitation.generation;

import org.slf4j.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.Clock;
import java.util.*;
import java.util.regex.Pattern;

/** Bounded dry-run only. No public endpoint and no automatic asset deletion. */
@Component
public class GenerationReconciler implements ApplicationRunner {
    public record Report(List<Long> staleOperations,List<String> unreferencedDirectoryNames,int examined) {}
    private static final Logger log=LoggerFactory.getLogger(GenerationReconciler.class);
    private static final Pattern NAME=Pattern.compile("generation-([1-9][0-9]*)-([0-9a-f-]{36})\\.(stage|ready)");
    private final GenerationFiles files;
    private final GenerationReconciliationReader reader;
    private final GenerationProperties policy;
    private final Clock clock;
    private final boolean onStartup;
    public GenerationReconciler(GenerationFiles files,GenerationReconciliationReader reader,GenerationProperties policy,@Qualifier("generationClock") Clock clock,
            @Value("${app.generation.reconcile-on-start:false}") boolean onStartup) {
        this.files=files; this.reader=reader; this.policy=policy; this.clock=clock;
        this.onStartup=onStartup;
    }
    @Override public void run(ApplicationArguments args) throws IOException { if(onStartup) dryRun(); }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public Report dryRun() throws IOException {
        var stale=reader.stale(clock.instant());
        var candidates=new ArrayList<String>(); int examined=0;
        try (var directories=Files.newDirectoryStream(files.root(),"generation-*")) {
            for (Path directory:directories) {
                if (examined++>=100) { examined=100; break; }
                var match=NAME.matcher(directory.getFileName().toString());
                if (!match.matches() || !Files.isDirectory(directory,LinkOption.NOFOLLOW_LINKS)
                        || Files.getLastModifiedTime(directory,LinkOption.NOFOLLOW_LINKS).toInstant().plusSeconds(policy.reconciliationGraceSeconds()).isAfter(clock.instant())) continue;
                Long invitation;
                try { invitation=Long.valueOf(match.group(1)); UUID.fromString(match.group(2)); }
                catch (IllegalArgumentException invalid) { continue; }
                if (!reader.referenced(invitation,match.group(2),directory.resolve("invitation-"+invitation+".png").toString(),directory.resolve("invitation-"+invitation+".pdf").toString()))
                    candidates.add(directory.getFileName().toString());
            }
        }
        log.info("event=generation_reconciliation_dry_run staleCount={} candidateCount={} examined={}",stale.size(),candidates.size(),examined);
        return new Report(List.copyOf(stale),List.copyOf(candidates),examined);
    }
}
