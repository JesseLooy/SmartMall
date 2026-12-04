package org.agent.diagnosis.entity;

import lombok.AllArgsConstructor;
import lombok.Data;

@Data
@AllArgsConstructor
public class DiagnosisTestCase {


    private String orderId;


    private String expectedCode;


}