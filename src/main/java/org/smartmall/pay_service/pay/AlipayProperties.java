package org.smartmall.pay_service.pay;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "alipay")
public class AlipayProperties {

    private String appId;

    private String sellerId;

    /**
     * 应用私钥，不是支付宝公钥。
     */
    private String privateKey;

    /**
     * 支付宝公钥，不是应用公钥。
     */
    private String alipayPublicKey;

    private String gatewayUrl;

    private String notifyUrl;

    private String returnUrl;

    private String charset = "UTF-8";

    private String signType = "RSA2";

    private String format = "json";
}
