package com.company.catalogsync.ingestion;

import com.company.catalogsync.config.CatalogSyncProperties;
import com.company.catalogsync.enums.RunMode;
import com.company.catalogsync.enums.SourceType;
import com.company.catalogsync.enums.TriggerType;
import com.company.catalogsync.exception.RunInProgressException;
import com.company.catalogsync.integration.flow.IngestionFlow;
import com.company.catalogsync.integration.source.InboundFileSource;
import com.company.catalogsync.model.PartnerConfig;
import com.company.catalogsync.model.RunContext;
import com.company.catalogsync.model.RunOpenRequest;
import com.company.catalogsync.repository.PartnerRepository;
import com.company.catalogsync.service.PartnerConfigService;
import com.company.catalogsync.service.RunService;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * Pull channels: partner REST API, S3 and shared folder. Used by the nightly schedule (02:00 IST),
 * folder polling and the manual trigger. One run per file; the partner lock prevents overlaps.
 */
@Service
@Slf4j
public class ScheduledSources {

    private final PartnerRepository partnerRepository;
    private final PartnerConfigService loader;
    private final RunService runService;
    private final IngestionFlow flow;
    private final Map<SourceType, InboundFileSource> fileSources = new EnumMap<>(SourceType.class);
    private final int parallelPartners;

    public ScheduledSources(PartnerRepository partnerRepository, PartnerConfigService loader, RunService runService,
                            IngestionFlow flow, List<InboundFileSource> sources, CatalogSyncProperties props) {
        this.partnerRepository = partnerRepository;
        this.loader = loader;
        this.runService = runService;
        this.flow = flow;
        sources.forEach(s -> fileSources.put(s.sourceType(), s));
        this.parallelPartners = props.parallelPartners();
    }

    /** Runs every enabled API, S3 and folder partner, up to N partners in parallel; waits for all. */
    public void runAll(TriggerType trigger, List<SourceType> sourceTypes) {
        List<PartnerConfig> partners = partnerRepository.findByEnabledTrueAndSourceTypeIn(sourceTypes).stream()
                .map(loader::toConfig).toList();
        if (partners.isEmpty()) {
            return;
        }
        log.info("{} sync started for {} partners", trigger, partners.size());
        Semaphore slots = new Semaphore(parallelPartners);
        List<Future<?>> futures = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            for (PartnerConfig p : partners) {
                futures.add(pool.submit(() -> {
                    slots.acquireUninterruptibly();
                    try {
                        runPartner(p, trigger, "scheduler");
                    } catch (RuntimeException e) {
                        log.error("{} sync of partner {} failed", trigger, p.code(), e);
                    } finally {
                        slots.release();
                    }
                }));
            }
        }
        log.info("{} sync finished for {} partners", trigger, futures.size());
    }

    /** The files waiting for a folder or S3 partner; nothing is claimed. */
    public List<InboundFileSource.WaitingFile> peek(PartnerConfig partner) {
        InboundFileSource source = fileSources.get(partner.sourceType());
        return source == null ? List.of() : source.peek(partner);
    }

    /** Runs one partner's pull source in the calling thread. */
    public void runPartner(PartnerConfig partner, TriggerType trigger, String by) {
        if (partner.sourceType() == SourceType.API) {
            try {
                RunContext ctx = runService.open(new RunOpenRequest(partner, RunMode.LOAD, trigger, SourceType.API,
                        by, null, null, 1, null));
                flow.process(ctx);
            } catch (RunInProgressException e) {
                log.info("Partner {} skipped: run {} in progress", partner.code(), e.activeRunId());
            }
            return;
        }
        InboundFileSource source = fileSources.get(partner.sourceType());
        if (source == null) {
            log.warn("No inbound source for partner {} ({})", partner.code(), partner.sourceType());
            return;
        }
        List<InboundFileSource.ClaimedFile> files = source.claimNew(partner);
        for (int i = 0; i < files.size(); i++) {
            InboundFileSource.ClaimedFile file = files.get(i);
            RunContext ctx;
            try {
                ctx = runService.open(new RunOpenRequest(partner, RunMode.LOAD, trigger, partner.sourceType(),
                        by, file.input(), null, 1, null));
            } catch (RunInProgressException e) {
                log.info("Partner {} busy (run {}); {} files left for the next run", partner.code(), e.activeRunId(), files.size() - i);
                files.subList(i, files.size()).forEach(f -> f.release().run());
                return;
            }
            ctx.onCompletion(file.onComplete());
            flow.process(ctx);
        }
    }
}
