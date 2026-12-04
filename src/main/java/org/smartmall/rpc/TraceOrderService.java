package org.smartmall.rpc;

import org.smartmall.rpc.dto.Order;

import java.util.List;

/**
 * 订单服务 RPC 接口
 *
 * AI Service / 其他微服务只依赖该接口，
 * 不需要知道服务端使用 Redis、MySQL 还是 MapDB。
 */
public interface TraceOrderService {

    /**
     * 查询用户全部订单
     */
    List<Order> selectAllOrders(String userId);

    /**
     * 根据状态查询用户订单
     */
    List<Order> selectOrdersByStatus(
            String userId,
            String status
    );

    /**
     * userId + orderId 查询订单
     */
    Order getOrderByUserAndOrderId(
            String userId,
            String orderId
    );

    /**
     * 根据 orderId 查询订单
     *
     * Redis优先，Miss后查询MySQL。
     */
    Order getOrderByOrderId(
            String orderId
    );

    /**
     * 查询订单完整本地链路
     *
     * 数据来源：MapDB
     */
    String getOrderTraceInf(
            String orderId
    );

    /**
     * 查询 Redis 相关链路
     */
    String getRedisDetail(
            String orderId
    );

    /**
     * 查询 MQ 相关链路
     */
    String getMqDetail(
            String orderId
    );

    /**
     * 查询 MySQL 相关链路
     */
    String getMysqlDetail(
            String orderId
    );
}