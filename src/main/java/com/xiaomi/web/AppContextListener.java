package com.xiaomi.web;

import com.xiaomi.infra.Config;
import com.xiaomi.infra.DataSourceFactory;
import com.xiaomi.job.JobScheduler;
import com.xiaomi.service.SlaServiceImpl;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;

/**
 * 应用启动入口：建连接池、启动定时任务；关闭时反向释放。
 */
@WebListener
public class AppContextListener implements ServletContextListener {

    public static final String ATTR_DATASOURCE = "mi.dataSource";
    public static final String ATTR_JOBS = "mi.jobs";

    private static final Logger log = LoggerFactory.getLogger(AppContextListener.class);

    private DataSource dataSource;
    private JobScheduler jobs;

    @Override
    public void contextInitialized(ServletContextEvent event) {
        dataSource = DataSourceFactory.create(new Config());
        jobs = new JobScheduler(new SlaServiceImpl(dataSource));
        jobs.start();
        event.getServletContext().setAttribute(ATTR_DATASOURCE, dataSource);
        event.getServletContext().setAttribute(ATTR_JOBS, jobs);
        log.info("mi-service-desk 启动完成");
    }

    @Override
    public void contextDestroyed(ServletContextEvent event) {
        if (jobs != null) {
            jobs.stop();
        }
        if (dataSource instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception e) {
                log.warn("关闭连接池失败", e);
            }
        }
        log.info("mi-service-desk 已停止");
    }
}
