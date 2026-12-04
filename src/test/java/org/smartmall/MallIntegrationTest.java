package org.smartmall;

import org.apache.rocketmq.spring.core.RocketMQTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** Keep the real application wiring and substitute the external message broker. */
public abstract class MallIntegrationTest {
    @MockitoBean
    protected RocketMQTemplate messages;

}
