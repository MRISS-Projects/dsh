package com.mriss.dsh.data;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point of the shared data module: the document model and its persistence.
 */
@SpringBootApplication
public class DshDataApplication {

    static final Logger logger = LoggerFactory.getLogger(DshDataApplication.class);

    /**
     * Starts the Spring application context of this module.
     *
     * @param args the command-line arguments, passed to Spring
     */
    public static void main(String[] args) {
        SpringApplication.run(DshDataApplication.class, args);
        logger.info("Main application run!!!");
    }
}
