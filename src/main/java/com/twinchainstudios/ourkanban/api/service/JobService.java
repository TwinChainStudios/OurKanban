package com.twinchainstudios.ourkanban.api.service;

import com.twinchainstudios.ourkanban.api.core.ApiContext;
import com.twinchainstudios.ourkanban.api.core.ApiException;
import com.twinchainstudios.ourkanban.api.core.ApiProblemHandler;
import com.twinchainstudios.ourkanban.api.model.Job;
import com.twinchainstudios.ourkanban.api.repo.JobRepo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Map;
import java.util.function.DoubleConsumer;

/** Runs long operations in the background and tracks them as {@link Job}s. */
@Service
public class JobService {

    private static final Logger log = LoggerFactory.getLogger(JobService.class);

    public interface Work {
        /** Returns the job result; call progress.accept(0..1) to report progress. */
        Map<String, Object> run(DoubleConsumer progress, Job job) throws Exception;
    }

    private final JobRepo jobs;
    private final TransactionTemplate tx;
    private final TaskExecutor executor;
    private final Views views;

    public JobService(JobRepo jobs, TransactionTemplate tx,
                      @org.springframework.beans.factory.annotation.Qualifier("apiJobExecutor") TaskExecutor executor, Views views) {
        this.jobs = jobs;
        this.tx = tx;
        this.executor = executor;
        this.views = views;
    }

    /** Creates the job now and starts it once the calling transaction commits. */
    public Job start(String kind, Work work) {
        ApiContext ctx = ApiContext.require();
        Job job = new Job();
        job.userId = ctx.userId;
        job.kind = kind;
        jobs.save(job);
        Long id = job.id;
        ApiContext copy = copy(ctx);
        Runnable launch = () -> executor.execute(() -> execute(id, copy, work));
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() { launch.run(); }
            });
        } else {
            launch.run();
        }
        return job;
    }

    private void execute(Long id, ApiContext ctx, Work work) {
        ApiContext.set(ctx);
        try {
            Job snapshot = tx.execute(s -> {
                Job j = jobs.findById(id).orElseThrow();
                if (j.cancelRequested) {
                    j.status = "CANCELLED";
                    j.finishedAt = Instant.now();
                    return null;
                }
                j.status = "RUNNING";
                return j;
            });
            if (snapshot == null) return;
            Map<String, Object> result = tx.execute(s -> {
                try {
                    return work.run(p -> { }, snapshot);
                } catch (RuntimeException e) {
                    throw e;
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            });
            tx.executeWithoutResult(s -> jobs.findById(id).ifPresent(j -> {
                j.status = j.cancelRequested ? "CANCELLED" : "SUCCEEDED";
                j.progress = 1;
                j.result = views.writeJson(result);
                j.finishedAt = Instant.now();
            }));
        } catch (Exception e) {
            if (!(e instanceof ApiException)) log.warn("Job {} failed", id, e);
            Map<String, Object> problem = e instanceof ApiException a
                    ? ApiProblemHandler.body(a.status(), a.code(), a.getMessage(), a.extra())
                    : ApiProblemHandler.body(500, "internal_error", "The job failed", null);
            tx.executeWithoutResult(s -> jobs.findById(id).ifPresent(j -> {
                j.status = "FAILED";
                j.error = views.writeJson(problem);
                j.finishedAt = Instant.now();
            }));
        } finally {
            ApiContext.clear();
        }
    }

    private static ApiContext copy(ApiContext c) {
        ApiContext n = new ApiContext();
        n.userId = c.userId;
        n.username = c.username;
        n.tokenType = c.tokenType;
        n.apiKeyId = c.apiKeyId;
        n.grantId = c.grantId;
        n.scopes = c.scopes;
        n.keyProjectIds = c.keyProjectIds;
        n.keyWorkGroupIds = c.keyWorkGroupIds;
        n.source = c.source;
        n.agent = c.agent;
        n.agentReason = c.agentReason;
        n.requestId = c.requestId;
        n.ip = c.ip;
        n.userAgent = c.userAgent;
        return n;
    }
}
