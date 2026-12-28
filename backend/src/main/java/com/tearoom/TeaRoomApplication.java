package com.tearoom;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@MapperScan("com.tearoom.mapper")
public class TeaRoomApplication {
    public static void main(String[] args) {
        SpringApplication.run(TeaRoomApplication.class, args);
    }
}
