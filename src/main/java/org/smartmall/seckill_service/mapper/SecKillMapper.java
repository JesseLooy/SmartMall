package org.smartmall.seckill_service.mapper;

import org.apache.ibatis.annotations.Param;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;
import org.smartmall.seckill_service.entity.Product;
import org.smartmall.seckill_service.entity.SeckillActivity;
import org.smartmall.seckill_service.entity.SeckillProduct;
import org.smartmall.seckill_service.entity.SeckillProductVO;

import java.util.List;

@Mapper
public interface SecKillMapper {

    record StockPreparation(long expireTimeMs, String checkoutProduct) { }

    @Insert("""
        INSERT INTO seckill_stock_preparation (seckill_product_id, expire_time_ms, checkout_product)
        VALUES (#{seckillProductId}, #{expireTimeMs}, #{checkoutProduct})
        """)
    void enqueueStockPreparation(@Param("seckillProductId") long seckillProductId,
                                 @Param("expireTimeMs") long expireTimeMs,
                                 @Param("checkoutProduct") String checkoutProduct);

    @Select("""
        SELECT seckill_product_id FROM seckill_stock_preparation
        WHERE next_attempt_at <= CURRENT_TIMESTAMP
        ORDER BY next_attempt_at, seckill_product_id
        LIMIT 16
        """)
    List<Long> selectDueStockPreparations();

    @Select("""
        SELECT expire_time_ms AS expireTimeMs, checkout_product AS checkoutProduct
        FROM seckill_stock_preparation
        WHERE seckill_product_id = #{seckillProductId} AND next_attempt_at <= CURRENT_TIMESTAMP
        FOR UPDATE
        """)
    StockPreparation lockDueStockPreparation(long seckillProductId);

    @Update("""
        UPDATE seckill_stock_preparation
        SET next_attempt_at = TIMESTAMPADD(SECOND, 5, CURRENT_TIMESTAMP)
        WHERE seckill_product_id = #{seckillProductId} AND next_attempt_at <= CURRENT_TIMESTAMP
        """)
    void deferStockPreparation(long seckillProductId);

    @Delete("DELETE FROM seckill_stock_preparation WHERE seckill_product_id = #{seckillProductId}")
    void completeStockPreparation(long seckillProductId);

    @Select("""
        SELECT
            sp.seckill_product_id AS seckillProductId,
            sp.activity_id AS activityId,

            sp.seckill_price AS seckillPrice,
            sp.seckill_stock AS seckillStock,
            sp.limit_per_user AS limitPerUser,

            sa.activity_name AS activityName,
            sa.start_time AS startTime,
            sa.end_time AS endTime,

            p.product_id AS productId,
            p.product_name AS productName,
            p.price AS originalPrice,
            p.image_url AS imageUrl,
            p.description AS description,
            p.brand AS brand,
            p.sales AS sales

        FROM seckill_product sp

        INNER JOIN seckill_activity sa
            ON sp.activity_id = sa.activity_id

        INNER JOIN product p
            ON sp.product_id = p.product_id

        WHERE sa.start_time <= NOW()
          AND sa.end_time > NOW()
          AND sa.status = 1
          AND p.status = 1

        ORDER BY sa.start_time, sp.activity_id
        """)
    List<SeckillProductVO> selectSecKillList();


    @Select("""
        SELECT
            product_id AS productId,
            type_id AS typeId,
            product_name AS productName,
            price,
            stock,
            image_url AS imageUrl,
            description,
            brand,
            keywords,
            sales,
            status
        FROM product
        WHERE status = 1
          AND stock > 0
        ORDER BY RAND()
        LIMIT #{count}
        """)
    List<Product> selectRandomProducts(@Param("count") int productCount);

    @Insert("""
    INSERT INTO seckill_activity (
        activity_id,
        activity_name,
        start_time,
        end_time,
        status,
        create_time
    )
    VALUES (
        #{activityId},
        #{activityName},
        #{startTime},
        #{endTime},
        #{status},
        NOW()
    )
    """)
    void insertActivity(SeckillActivity activity);

    @Update("""
    UPDATE product
    SET stock = stock - #{seckillStock}
    WHERE product_id = #{productId}
      AND stock >= #{seckillStock}
    """)
    int reserveProductStock(Long productId, int seckillStock);

    @Update("""
        UPDATE product SET stock = stock + #{quantity}
        WHERE product_id = #{productId}
        """)
    int returnProductStock(@Param("productId") long productId, @Param("quantity") int quantity);

    @Select("""
        SELECT product_id, seckill_stock FROM seckill_product
        WHERE seckill_product_id = #{seckillProductId}
        FOR UPDATE
        """)
    SeckillProduct selectAllocationForUpdate(long seckillProductId);

    @Select("""
        SELECT EXISTS (SELECT 1 FROM seckill_stock_return
                       WHERE source_type = #{sourceType} AND source_id = #{sourceId})
        """)
    boolean stockReturnRecorded(@Param("sourceType") String sourceType, @Param("sourceId") long sourceId);

    @Insert("""
        INSERT INTO seckill_stock_return (source_type, source_id) VALUES (#{sourceType}, #{sourceId})
        """)
    void recordStockReturn(@Param("sourceType") String sourceType, @Param("sourceId") long sourceId);

    @Insert("""
    INSERT INTO seckill_product (
        seckill_product_id,
        activity_id,
        product_id,
        seckill_price,
        seckill_stock,
        limit_per_user,
        create_time
    )
    VALUES (
        #{seckillProductId},
        #{activityId},
        #{productId},
        #{seckillPrice},
        #{seckillStock},
        #{limitPerUser},
        NOW()
    )
    """)
    void insertSeckillProduct(SeckillProduct seckillProduct);

    @Select("""
        SELECT
            sp.seckill_product_id AS seckillProductId,
            sp.activity_id        AS activityId,
            sp.seckill_price      AS seckillPrice,
            sp.seckill_stock      AS seckillStock,
            sp.limit_per_user     AS limitPerUser,
        
            sa.activity_name      AS activityName,
            sa.start_time         AS startTime,
            sa.end_time           AS endTime,
        
            p.product_id          AS productId,
            p.product_name        AS productName,
            p.price               AS originalPrice,
            p.image_url           AS imageUrl,
            p.description         AS description,
            p.brand               AS brand,
            p.sales               AS sales
        FROM seckill_product sp
        
        INNER JOIN seckill_activity sa
            ON sp.activity_id = sa.activity_id
        
        INNER JOIN product p
            ON sp.product_id = p.product_id
        
        WHERE sa.start_time <= NOW()
          AND sa.end_time >= NOW()
          AND sp.seckill_product_id = #{productId}
    """)
    SeckillProductVO selectSeckillProductById(String productId);

}
