package ru.vladlenblch.labs_work.storage;

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;
import jakarta.servlet.annotation.WebListener;

@WebListener
public class PoolShutdown implements ServletContextListener {
    @Override
    public void contextDestroyed(ServletContextEvent event) {
        StudsDataSource.closePools();
    }
}
