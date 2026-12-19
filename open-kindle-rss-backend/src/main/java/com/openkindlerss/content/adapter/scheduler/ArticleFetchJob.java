package com.openkindlerss.content.adapter.scheduler;

import com.openkindlerss.content.application.ArticleContentService;

import org.quartz.DisallowConcurrentExecution;
import org.quartz.JobExecutionContext;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.quartz.QuartzJobBean;

/**
 * Quartz 正文抓取作业：仅负责编排，实际领取租约、抓取、提取与回写由
 * {@link ArticleContentService} 完成。
 *
 * <p>禁止同一作业并发执行；数据库租约仍作为跨实例/重复触发的第二道保护。
 *
 * @author zhangjie
 */
@DisallowConcurrentExecution
public class ArticleFetchJob extends QuartzJobBean {

    private ArticleContentService articleContentService;

    /**
     * 由 Spring Quartz JobFactory 注入应用服务。
     */
    @Autowired
    public void setArticleContentService(ArticleContentService articleContentService) {
        this.articleContentService = articleContentService;
    }

    @Override
    protected void executeInternal(JobExecutionContext context) {
        articleContentService.fetchDue();
    }
}
