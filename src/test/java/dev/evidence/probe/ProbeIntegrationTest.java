package dev.evidence.probe;

import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import dev.evidence.contract.ProbeContract.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = org.smartmall.SmartMallApplication.class) @AutoConfigureMockMvc
class ProbeIntegrationTest extends org.smartmall.MallIntegrationTest {
    @Autowired ObservationStore observations;@Autowired ProbeService service;@Autowired JdbcTemplate db;@Autowired MockMvc mvc;
    @Test void ingestionIsIdempotentAndNeverInventsMissingMqFacts() {
        String tid="trace-"+UUID.randomUUID();var b=new ObservationStore.Batch("event-one",tid,"777",1001L,"customer","seckill-service",List.of(new Fact("trace.mq","TIMEOUT","SUCCESS","seckill-service",Instant.now())));
        observations.append(b);observations.append(b);assertEquals(1,observations.facts(tid,"trace").size());
        assertTrue(service.query("MQ",new Query(tid,"operator",Map.of())).facts().isEmpty());
    }
    @Test void traceOwnershipCannotBeRebound(){String tid="trace-"+UUID.randomUUID();observations.append(new ObservationStore.Batch("event-a",tid,"111",1001L,"customer","order",List.of(new Fact("trace.order","SUCCESS","SUCCESS","order",Instant.now()))));assertThrows(Exception.class,()->observations.append(new ObservationStore.Batch("event-b",tid,"222",1002L,"victim","order",List.of(new Fact("trace.order","SUCCESS","SUCCESS","order",Instant.now())))));}
    @Test void queryChecksOrderOwner() {
        db.update("INSERT INTO ai_order_view(order_id,user_id,status,payment_status) VALUES('10002','customer','PENDING','UNPAID')");
        assertEquals("PENDING",service.query("ORDER",new Query(null,"customer",Map.of("orderId","10002"))).data().get("status"));
        assertThrows(Exception.class,()->service.query("ORDER",new Query(null,"attacker",Map.of("orderId","10002"))));
    }
    @Test void toolsRequireInternalCredential()throws Exception {mvc.perform(post("/internal/tools/TRACE").contentType("application/json").content("{}")).andExpect(status().isUnauthorized());}
    @Test void readCredentialCannotTriggerRecovery()throws Exception {mvc.perform(post("/internal/recovery").header("X-Probe-Token","demo-probe-token").contentType("application/json").content("{}")).andExpect(status().isForbidden());}
    @Test void directRecoveryIsDisabled(){assertEquals("DISABLED",service.recover(new RecoveryCommand("PLAN-test","trace-a","ROLLBACK_SECKILL_STOCK","operator","x".repeat(64))).status());}
}
