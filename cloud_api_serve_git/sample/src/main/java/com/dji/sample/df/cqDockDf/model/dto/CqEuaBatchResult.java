package com.dji.sample.df.cqDockDf.model.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
public class CqEuaBatchResult {
    private List<Long> succeededIds;
    private List<Failure> failures;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Failure {
        private Long id;
        private String message;
    }
}
