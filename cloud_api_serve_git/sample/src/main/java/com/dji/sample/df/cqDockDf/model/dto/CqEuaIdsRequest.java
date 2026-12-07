package com.dji.sample.df.cqDockDf.model.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import lombok.Data;

import java.util.List;

@Data
public class CqEuaIdsRequest {
    @JsonAlias({"record_ids"})
    private List<Long> ids;
}
