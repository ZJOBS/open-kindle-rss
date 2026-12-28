package com.openkindlerss.operations.adapter.scheduler;

import com.openkindlerss.operations.application.RecoveryService;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.quartz.QuartzJobBean;

/**
 * Quartz 恢复作业：仅负责编排，过期租约统计与过期 {@code SENDING} 保守核对由
 * {@link RecoveryService} 完成。
 *
 * <p>禁止同一作业并发执行；过期 {@code SENDING} 只转为 {@code UNCERTAIN} 并保留审计，不自动重发。
 *
 * @author zhangjie
 */
@DisallowConcurrentExecution
public class RecoveryJob extends QuartzJobBean {

    private RecoveryService recoveryService;

    /**
     * 由 Spring Quartz JobFactory 注入应用服务。
     */
    @Autowired
    public void setRecoveryService(RecoveryService recoveryService) {
        this.recoveryService = recoveryService;
    }

    @Override
    protected void executeInternal(JobExecutionContext context) {
        recoveryService.runDue();
    }
}
