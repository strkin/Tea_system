package com.tearoom.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("t_sys_config")
public class SysConfig {
    @TableId(type = IdType.AUTO)
    private Long id;
    private String cfgKey;
    private String cfgValue;
    private String cfgName;
    private String cfgUnit;
    private Integer minValue;
    private Integer maxValue;
    private Integer sortNo;
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime updatedAt;
}
