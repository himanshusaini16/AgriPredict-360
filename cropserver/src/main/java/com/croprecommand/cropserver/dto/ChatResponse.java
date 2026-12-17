package com.croprecommand.cropserver.dto;

import com.croprecommand.cropserver.Crop.PredictionResult;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatResponse {
    private String reply;
    private String interactionId;
    private PredictionResult prediction;
    private Map<String, Float> modelInputs;
}
