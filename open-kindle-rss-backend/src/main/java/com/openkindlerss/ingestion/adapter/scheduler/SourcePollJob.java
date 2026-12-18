package com.openkindlerss.ingestion.adapter.scheduler;

import com.openkindlerss.ingestion.application.FeedPollService;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.quartz.QuartzJobBean;

/**
 * Quartz 源轮询作业：仅负责编排，实际领取租约、抓取与入库由 {@link FeedPollService} 完成。
 *
 * <p>禁止同一作业并发执行；数据库租约仍作为跨实例/重复触发的第二道幂等保护。
 *
 * @author zhangjie
 */
@DisallowConcurrentExecution
public class SourcePollJob extends QuartzJobBean {

    private FeedPollService pollService;

    /**
     * 由 Spring Quartz JobFactory 注入应用服务。
     */
    @Autowired
    public void setPollService(FeedPollService pollService) {
        this.pollService = pollService;
    }

    @Override
    protected void executeInternal(JobExecutionContext context) {
        pollService.pollDueSources();
    }
}
