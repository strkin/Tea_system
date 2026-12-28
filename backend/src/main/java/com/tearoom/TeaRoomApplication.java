package com.tearoom;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.tearoom.mapper")
public class TeaRoomApplication {
    public static void main(String[] args) {
        SpringApplication.run(TeaRoomApplication.class, args);
    }
}
