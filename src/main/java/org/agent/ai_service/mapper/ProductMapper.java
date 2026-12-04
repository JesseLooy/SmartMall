package org.agent.ai_service.mapper;

import org.agent.ai_service.entity.Product;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface ProductMapper {

    @Select("""
        <script>
        SELECT *
        FROM product
        WHERE status = 1 AND stock > 0 AND product_id IN
        <foreach collection="ids"
                 item="id"
                 open="("
                 separator=","
                 close=")">
            #{id}
        </foreach>
        </script>
""")
    List<Product> selectByIds(@Param("ids") List<Long> ids);

}
