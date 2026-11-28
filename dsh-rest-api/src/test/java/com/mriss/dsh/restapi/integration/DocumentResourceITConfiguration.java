package com.mriss.dsh.restapi.integration;

import java.io.File;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The two PDF fixtures {@link DocumentResourceIT} submits, as beans.
 */
@Configuration
class DocumentResourceITConfiguration {

    @Bean(name = "testFile1")
    public File getTestFile1() {
        return new File("target/test-classes/pdf/bbc-news-1.pdf");
    }

    @Bean(name = "testFile2")
    public File getTestFile2() {
        return new File("target/test-classes/pdf/edition.cnn.com-1.pdf");
    }
}
