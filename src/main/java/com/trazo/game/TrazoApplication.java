package com.trazo.game;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;
@SpringBootApplication
@EnableScheduling
public class TrazoApplication {
    public static void main(String[] args) { SpringApplication.run(TrazoApplication.class,args); }
}
