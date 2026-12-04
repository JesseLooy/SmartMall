package org.smartmall.seckill_service.mapper;

import org.apache.ibatis.annotations.Param;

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
