package dev.counterpost;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class CounterpostApplication {

    public static void main(String[] args) {
        if (args.length == 1 && args[0].equals("migrate")) {
            Migration.run(System.getenv());
            return;
        }
        SpringApplication.run(CounterpostApplication.class, args);
    }
}
