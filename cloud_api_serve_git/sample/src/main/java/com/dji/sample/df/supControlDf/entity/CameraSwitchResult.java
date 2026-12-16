package com.dji.sample.df.supControlDf.entity;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * 机场监控视频流切换结果。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CameraSwitchResult implements Serializable {

    private boolean success;

    private String status;

    private String message;
}
