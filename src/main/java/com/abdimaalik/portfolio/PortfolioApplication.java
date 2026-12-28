package com.abdimaalik.portfolio;

import com.abdimaalik.portfolio.model.Portfolio;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import javax.sql.DataSource;

@SpringBootApplication
public class PortfolioApplication {

    public static void main(String[] args) {
        SpringApplication.run(PortfolioApplication.class, args);
    }

    @Bean
    Portfolio portfolio(DataSource dataSource) {
        return new Portfolio(dataSource);
    }
}
