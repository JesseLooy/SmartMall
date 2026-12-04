package org.agent.diagnosis.tools;

import org.springframework.stereotype.Component;

import org.smartmall.rpc.TraceOrderService;
import org.smartmall.rpc.dto.Order;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

@Component
public class QueryTools {

    private final TraceOrderService orderService;

    public QueryTools(TraceOrderService orderService) {
        this.orderService = orderService;
    }



    @Tool(description = "根据订单号查询订单信息,如果返回为空,说明该订单不存在")
    public Order getOrderByUserId(@ToolParam(description = "订单号") String orderId){
        return orderService.getOrderByOrderId(orderId);
    }
    @Tool(description = """
        根据订单号查询订单完整业务链路总览信息。

        查询范围包括：
        - Redis阶段：库存扣减、订单缓存写入情况
        - RocketMQ阶段：消息发送、消息消费情况
        - MySQL阶段：订单落库执行情况

        返回结果表示订单各阶段的执行状态，
        用于帮助进一步决定是否需要调用 Redis、MQ、MySQL 详细查询工具。

        注意：
        - 如果返回为空，表示没有找到该订单对应的链路记录，
          不代表某个阶段执行失败。
        - SUCCESS 表示该阶段明确执行成功。
        - FAILED 表示该阶段明确执行失败。
        - UNKNOWN 表示无法确认该阶段执行结果。
        """)
    public String getOrderTrace(@ToolParam(description = "订单号") String orderId){
        String inf = orderService.getOrderTraceInf(orderId);
        System.out.println(orderId + ":inf: " + inf);
        return inf;
    }


    @Tool(description = """
        查询指定订单在 Redis 阶段的详细执行信息。

        该工具用于在订单链路总览发现 Redis 阶段异常后，
        进一步分析 Redis 库存扣减以及订单缓存状态。

        查询内容包括：
        - Redis 秒杀库存扣减结果
        - Redis 返回状态码及对应含义
        - 订单信息是否成功写入 Redis
        - Redis Key 当前状态

        Redis库存扣减返回值说明：
        - 0：库存扣减成功，可以继续执行后续订单流程
        - 1：秒杀活动结束或订单已失效，库存扣减失败
        - 2：秒杀商品库存不足，库存扣减失败
        - 3：Redis/Lua执行异常，库存扣减失败

        注意：
        - 该工具用于获取 Redis 详细证据，不负责最终故障判断。
        - 必须结合订单整体链路和其他组件信息进行分析。
        """)
    public String getRedisDetail(
            @ToolParam(description = "需要查询的订单号")
            String orderId) {
        return orderService.getRedisDetail(orderId);
    }

    @Tool(description = """
        查询指定订单在 RocketMQ 阶段的详细执行信息。

        该工具用于在订单链路总览发现 MQ 阶段异常后，
        进一步判断问题发生在消息发送阶段还是消息消费阶段。

        查询内容包括：
        - Producer 消息发送状态
        - Consumer 消息消费状态
        - Topic、Tag 等消息信息
        - 消息处理异常信息

        分析规则：
        - 如果 Producer 发送失败：
          表示订单服务发送消息阶段异常。

        - 如果 Producer 发送成功，
          但是 Consumer 消费失败：
          表示消息消费处理阶段异常。

        - 如果 MQ 没有异常记录，
          不能认为 MQ 一定正常，需要结合其他链路信息判断。

        注意：
        - 该工具用于获取 MQ 详细执行证据。
        - 不应在未查询订单链路总览时直接调用。
        """)
    public String getMqDetail(
            @ToolParam(description = "需要查询的订单号")
            String orderId) {

        return orderService.getMqDetail(orderId);
    }

    @Tool(description = """
        查询指定订单在 MySQL 持久化阶段的详细执行信息。

        该工具用于在订单链路总览发现数据库阶段异常后，
        进一步分析订单是否成功落库以及数据库执行情况。

        查询内容包括：
        - 订单是否成功插入数据库
        - 当前订单状态
        - MySQL 插入执行结果
        - SQL异常信息

        分析规则：
        - 如果 MQ 消费成功，但是 MySQL 落库失败：
          优先判断为数据库持久化阶段异常。

        - 如果前面的 Redis 或 MQ 阶段失败，
          MySQL 没有记录属于正常情况，
          不应直接认为数据库异常。

        注意：
        - 该工具只提供 MySQL 阶段证据。
        - 最终故障原因需要结合完整订单链路分析。
        """)
    public String getMysqlDetail(
            @ToolParam(description = "需要查询的订单号")
            String orderId) {

        return orderService.getMysqlDetail(orderId);
    }
}
