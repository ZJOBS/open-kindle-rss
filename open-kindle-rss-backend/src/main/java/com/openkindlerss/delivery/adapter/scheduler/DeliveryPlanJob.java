package com.openkindlerss.delivery.adapter.scheduler;

import com.openkindlerss.delivery.application.DeliveryAutomationService;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.quartz.QuartzJobBean;

/**
 * Quartz 自动投递计划作业：仅负责编排，实际窗口处理、构建与可选发送由
 * {@link DeliveryAutomationService} 完成。
 *
 * <p>禁止同一作业并发执行；数据库计划行锁、窗口游标条件更新与批次唯一键/租约仍是
 * 跨实例与重复触发的幂等保护。
 *
 * @author zhangjie
 */
@DisallowConcurrentExecution
public class DeliveryPlanJob extends QuartzJobBean {

    private DeliveryAutomationService automationService;

    /**
     * 由 Spring Quartz JobFactory 注入应用服务。
     */
    @Autowired
    public void setAutomationService(DeliveryAutomationService automationService) {
        this.automationService = automationService;
    }

    @Override
    protected void executeInternal(JobExecutionContext context) {
        automationService.runDue();
    }
}
