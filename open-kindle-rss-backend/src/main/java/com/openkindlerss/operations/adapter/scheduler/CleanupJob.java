package com.openkindlerss.operations.adapter.scheduler;

import com.openkindlerss.operations.application.OperationsCleanupService;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.quartz.QuartzJobBean;

/**
 * Quartz 周期清理 dry-run 作业：仅调用 dry-run 统计候选并写入清理审计记录，绝不删除数据。
 *
 * <p>真正的清理必须由已认证操作者查看 dry-run 结果后，通过受保护运维 API 显式确认执行。
 * 禁止同一作业并发执行。
 *
 * @author zhangjie
 */
@DisallowConcurrentExecution
public class CleanupJob extends QuartzJobBean {

    private OperationsCleanupService cleanupService;

    /**
     * 由 Spring Quartz JobFactory 注入应用服务。
     */
    @Autowired
    public void setCleanupService(OperationsCleanupService cleanupService) {
        this.cleanupService = cleanupService;
    }

    @Override
    protected void executeInternal(JobExecutionContext context) {
        cleanupService.dryRunScheduled();
    }
}
