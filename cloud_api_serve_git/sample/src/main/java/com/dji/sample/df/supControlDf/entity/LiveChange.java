package com.dji.sample.df.supControlDf.entity;

import lombok.Data;

import java.io.Serializable;

@Data
public class LiveChange implements Serializable {
    /**
     * 机场监视相机位置，enum_int：0 舱内、1 舱外
     */
    private Integer camera_position;

    private String video_id;
}
