package com.jeeplus.modules.api.utils.telebirr;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.jeeplus.common.utils.IdGen;
import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.net.ssl.*;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Telebirr 支付工具：ApplyFabricToken / CreateOrder / Paygate / QueryOrder
 * 官方文档：https://developer.ethiotelecom.et/docs/
 */
@Component
public class TelebirrPayUtils {

    private static final Logger logger = LoggerFactory.getLogger(TelebirrPayUtils.class);

    @Autowired
    private TelebirrProperties props;

    private final AtomicReference<String> cachedToken = new AtomicReference<>();
    private final AtomicLong tokenExpireAt = new AtomicLong(0);

    public void assertEnabled() {
        if (!props.isEnabled()) {
            throw new IllegalStateException("Telebirr 未启用，请在 application-*.yml 设置 telebirr.enabled=true 并填写凭证");
        }
        if (StringUtils.isAnyBlank(props.getFabricAppId(), props.getAppSecret(),
                props.getMerchantAppId(), props.getMerchantCode(), props.getNotifyUrl())) {
            throw new IllegalStateException("Telebirr 配置不完整：请填写 fabric-app-id / app-secret / merchant-app-id / merchant-code / notify-url");
        }
    }

    /**
     * 统一下单：按 integration-mode 返回 receiveCode（InApp）或 checkoutUrl（H5）
     */
    public TelebirrPreOrderResult createOrder(String orderNum, String amount, String title) throws Exception {
        assertEnabled();
        String tradeType = props.isInappMode() ? props.getTradeTypeInapp() : props.getTradeTypeH5();
        JSONObject bizContent = buildBizContent(orderNum, amount, title, tradeType);
        JSONObject resp = requestCreateOrder(bizContent);
        if (!isSuccess(resp)) {
            throw new RuntimeException("Telebirr 下单失败: " + resp.getString("msg") + " / " + resp.getString("code"));
        }
        JSONObject biz = resp.getJSONObject("biz_content");
        if (biz == null) {
            throw new RuntimeException("Telebirr 下单无 biz_content: " + resp.toJSONString());
        }
        TelebirrPreOrderResult result = new TelebirrPreOrderResult();
        result.setOrderNum(orderNum);
        result.setMerchantAppId(props.getMerchantAppId());
        result.setMerchantCode(props.getMerchantCode());
        result.setIntegrationMode(props.getIntegrationMode());
        result.setReceiveCode(biz.getString("receiveCode"));
        result.setPrepayId(biz.getString("prepay_id"));
        if (StringUtils.isBlank(result.getPrepayId()) && StringUtils.isNotBlank(result.getReceiveCode())) {
            // receiveCode 格式: TELEBIRR$BUYGOODS$merch$code$amount$prepay_id$timeout
            String[] parts = result.getReceiveCode().split("\\$");
            if (parts.length >= 5) {
                result.setPrepayId(parts[4]);
            }
        }
        if (props.isH5Mode()) {
            if (StringUtils.isBlank(result.getPrepayId())) {
                throw new RuntimeException("H5 模式缺少 prepay_id，无法拼装收银台 URL");
            }
            result.setCheckoutUrl(buildCheckoutUrl(result.getPrepayId()));
        } else {
            if (StringUtils.isBlank(result.getReceiveCode()) || !result.getReceiveCode().startsWith("TELEBIRR$")) {
                throw new RuntimeException("InApp 模式缺少合法 receiveCode: " + result.getReceiveCode());
            }
        }
        return result;
    }

    public String applyFabricToken() throws Exception {
        long now = System.currentTimeMillis();
        String token = cachedToken.get();
        if (StringUtils.isNotBlank(token) && now < tokenExpireAt.get()) {
            return token;
        }
        synchronized (this) {
            token = cachedToken.get();
            if (StringUtils.isNotBlank(token) && System.currentTimeMillis() < tokenExpireAt.get()) {
                return token;
            }
            Map<String, String> headers = new HashMap<>();
            headers.put("Content-Type", "application/json");
            headers.put("X-APP-Key", props.getFabricAppId());
            JSONObject body = new JSONObject();
            body.put("appSecret", props.getAppSecret());
            String raw = httpPost(props.getBaseUrl() + "/payment/v1/token", headers, body.toJSONString());
            JSONObject resp = JSON.parseObject(raw);
            String t = resp.getString("token");
            if (StringUtils.isBlank(t)) {
                throw new RuntimeException("ApplyFabricToken 失败: " + raw);
            }
            if (!t.startsWith("Bearer ")) {
                t = "Bearer " + t;
            }
            cachedToken.set(t);
            tokenExpireAt.set(System.currentTimeMillis() + props.getTokenCacheSeconds() * 1000L);
            return t;
        }
    }

    public JSONObject queryOrder(String merchOrderId) throws Exception {
        assertEnabled();
        String token = applyFabricToken();
        JSONObject bizContent = new JSONObject();
        bizContent.put("appid", props.getMerchantAppId());
        bizContent.put("merch_code", props.getMerchantCode());
        bizContent.put("merch_order_id", merchOrderId);

        Map<String, Object> req = new LinkedHashMap<>();
        req.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        req.put("method", "payment.queryorder");
        req.put("nonce_str", IdGen.uuid().replace("-", ""));
        req.put("sign_type", props.getSignType());
        req.put("version", props.getVersion());
        req.put("biz_content", bizContent);

        PrivateKey privateKey = TelebirrSignUtil.loadPrivateKey(props.getPrivateKeyPath());
        // 签名需将 biz_content 展平或按官方规则；多数 Demo 对整包除 sign 外字段签名，biz_content 为 JSON 字符串
        Map<String, Object> signMap = new LinkedHashMap<>(req);
        signMap.put("biz_content", bizContent.toJSONString());
        req.put("sign", TelebirrSignUtil.sign(signMap, privateKey));

        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("X-APP-Key", props.getFabricAppId());
        headers.put("Authorization", token);
        String raw = httpPost(props.getBaseUrl() + "/payment/v1/queryOrder", headers, JSON.toJSONString(req));
        return JSON.parseObject(raw);
    }

    /**
     * 解析 Notify。返回 merchOrderId；失败抛异常。
     * 兼容常见 JSON 字段：merch_order_id / outTradeNo / merchOrderId
     */
    public String parseNotifyAndGetOrderId(String rawBody) throws Exception {
        if (StringUtils.isBlank(rawBody)) {
            throw new IllegalArgumentException("empty notify body");
        }
        JSONObject json;
        try {
            json = JSON.parseObject(rawBody);
        } catch (Exception e) {
            // 兼容 form: key=value&...
            json = new JSONObject();
            for (String part : rawBody.split("&")) {
                int i = part.indexOf('=');
                if (i > 0) {
                    json.put(part.substring(0, i), java.net.URLDecoder.decode(part.substring(i + 1), "UTF-8"));
                }
            }
        }
        // 可选验签
        String sign = json.getString("sign");
        if (StringUtils.isNotBlank(sign) && StringUtils.isNotBlank(props.getPublicKeyPath())) {
            try {
                PublicKey pub = TelebirrSignUtil.loadPublicKey(props.getPublicKeyPath());
                Map<String, Object> map = new HashMap<>();
                for (String key : json.keySet()) {
                    map.put(key, json.get(key));
                }
                if (!TelebirrSignUtil.verify(map, sign, pub)) {
                    logger.warn("Telebirr notify 验签失败，继续尝试按业务字段解析（请确认公钥）");
                }
            } catch (Exception ex) {
                logger.warn("Telebirr notify 验签异常: {}", ex.getMessage());
            }
        }
        String status = firstNonBlank(json,
                "trade_status", "tradeStatus", "payment_status", "trans_status");
        if (StringUtils.isNotBlank(status)
                && !status.toUpperCase().contains("SUCCESS")
                && !"Completed".equalsIgnoreCase(status)
                && !"PAY_SUCCESS".equalsIgnoreCase(status)) {
            throw new IllegalStateException("notify status not success: " + status);
        }
        String orderId = firstNonBlank(json,
                "merch_order_id", "merchOrderId", "outTradeNo", "out_trade_no", "merch_orderId");
        if (StringUtils.isBlank(orderId) && json.getJSONObject("biz_content") != null) {
            JSONObject biz = json.getJSONObject("biz_content");
            orderId = firstNonBlank(biz,
                    "merch_order_id", "merchOrderId", "outTradeNo", "out_trade_no");
        }
        if (StringUtils.isBlank(orderId)) {
            throw new IllegalArgumentException("notify missing order id: " + rawBody);
        }
        return orderId;
    }

    private JSONObject requestCreateOrder(JSONObject bizContent) throws Exception {
        String token = applyFabricToken();
        Map<String, Object> req = new LinkedHashMap<>();
        req.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        req.put("method", "payment.preorder");
        req.put("nonce_str", IdGen.uuid().replace("-", ""));
        req.put("sign_type", props.getSignType());
        req.put("version", props.getVersion());
        req.put("biz_content", bizContent);

        PrivateKey privateKey = TelebirrSignUtil.loadPrivateKey(props.getPrivateKeyPath());
        Map<String, Object> signMap = new LinkedHashMap<>();
        signMap.put("timestamp", req.get("timestamp"));
        signMap.put("method", req.get("method"));
        signMap.put("nonce_str", req.get("nonce_str"));
        signMap.put("version", req.get("version"));
        // 官方 Demo 通常将 biz_content 对象字段展开参与签名，或整体 JSON 字符串；此处采用展开 biz_content
        for (String key : bizContent.keySet()) {
            signMap.put(key, bizContent.get(key));
        }
        req.put("sign", TelebirrSignUtil.sign(signMap, privateKey));

        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json");
        headers.put("X-APP-Key", props.getFabricAppId());
        headers.put("Authorization", token);

        String endpoint = props.isInappMode()
                ? "/payment/v1/inapp/createOrder"
                : "/payment/v1/merchant/preOrder";
        // H5 部分环境也兼容 inapp createOrder；若 merchant/preOrder 404 可改回 inapp
        String raw;
        try {
            raw = httpPost(props.getBaseUrl() + endpoint, headers, JSON.toJSONString(req));
        } catch (Exception ex) {
            if (!props.isInappMode()) {
                logger.warn("merchant/preOrder 失败，回退 inapp/createOrder: {}", ex.getMessage());
                raw = httpPost(props.getBaseUrl() + "/payment/v1/inapp/createOrder", headers, JSON.toJSONString(req));
            } else {
                throw ex;
            }
        }
        logger.info("Telebirr createOrder resp: {}", raw);
        return JSON.parseObject(raw);
    }

    private JSONObject buildBizContent(String orderNum, String amount, String title, String tradeType) {
        JSONObject biz = new JSONObject();
        biz.put("notify_url", props.getNotifyUrl());
        if (StringUtils.isNotBlank(props.getReturnUrl())) {
            biz.put("redirect_url", props.getReturnUrl());
        }
        biz.put("appid", props.getMerchantAppId());
        biz.put("merch_code", props.getMerchantCode());
        biz.put("merch_order_id", orderNum);
        biz.put("trade_type", tradeType);
        biz.put("title", sanitizeTitle(title));
        biz.put("total_amount", formatAmount(amount));
        biz.put("trans_currency", props.getCurrency());
        biz.put("timeout_express", props.getTimeoutExpress());
        biz.put("business_type", props.getBusinessType());
        // In-App 回跳标识（部分版本字段名 return_app）
        if (props.isInappMode()) {
            biz.put("return_app", props.getReturnAppAndroid());
        }
        return biz;
    }

    /**
     * H5 收银台：仅 6 字段签名
     * appid, merch_code, nonce_str, prepay_id, timestamp, sign_type
     */
    public String buildCheckoutUrl(String prepayId) throws Exception {
        String nonce = IdGen.uuid().replace("-", "");
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        Map<String, Object> signMap = new LinkedHashMap<>();
        signMap.put("appid", props.getMerchantAppId());
        signMap.put("merch_code", props.getMerchantCode());
        signMap.put("nonce_str", nonce);
        signMap.put("prepay_id", prepayId);
        signMap.put("timestamp", timestamp);
        signMap.put("sign_type", props.getSignType());
        PrivateKey privateKey = TelebirrSignUtil.loadPrivateKey(props.getPrivateKeyPath());
        String sign = TelebirrSignUtil.sign(signMap, privateKey);
        StringBuilder sb = new StringBuilder(props.getWebUrl());
        sb.append("appid=").append(enc(props.getMerchantAppId()));
        sb.append("&merch_code=").append(enc(props.getMerchantCode()));
        sb.append("&nonce_str=").append(enc(nonce));
        sb.append("&prepay_id=").append(enc(prepayId));
        sb.append("&timestamp=").append(enc(timestamp));
        sb.append("&sign_type=").append(enc(props.getSignType()));
        sb.append("&sign=").append(enc(sign));
        return sb.toString();
    }

    private static String sanitizeTitle(String title) {
        if (StringUtils.isBlank(title)) return "Payment";
        return title.replaceAll("[~`!#$%^*()\\-+=\\[\\]{}|;:'\",<>?/\\\\]", " ").trim();
    }

    private static String formatAmount(String amount) {
        if (StringUtils.isBlank(amount)) return "0.00";
        try {
            return String.format(java.util.Locale.US, "%.2f", Double.parseDouble(amount));
        } catch (Exception e) {
            return amount;
        }
    }

    private static boolean isSuccess(JSONObject resp) {
        if (resp == null) return false;
        return "SUCCESS".equalsIgnoreCase(resp.getString("result"))
                || "0".equals(resp.getString("code"));
    }

    private static String firstNonBlank(JSONObject json, String... keys) {
        for (String k : keys) {
            String v = json.getString(k);
            if (StringUtils.isNotBlank(v)) return v;
        }
        return null;
    }

    private static String enc(String v) throws Exception {
        return URLEncoder.encode(v == null ? "" : v, "UTF-8");
    }

    private String httpPost(String url, Map<String, String> headers, String body) throws Exception {
        trustAllIfNeeded();
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        if (headers != null) {
            for (Map.Entry<String, String> e : headers.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        conn.setRequestProperty("Content-Length", String.valueOf(bytes.length));
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        int code = conn.getResponseCode();
        InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
        if (in == null) {
            throw new RuntimeException("HTTP " + code + " empty body, url=" + url);
        }
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[2048];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        in.close();
        String resp = bos.toString("UTF-8");
        if (code >= 400) {
            throw new RuntimeException("HTTP " + code + ": " + resp);
        }
        return resp;
    }

    /** 沙箱证书偶发不完整，开发环境放宽校验；生产请配置正规证书链 */
    private void trustAllIfNeeded() {
        if (!"sandbox".equalsIgnoreCase(props.getMode())) {
            return;
        }
        try {
            TrustManager[] trustAll = new TrustManager[]{
                    new X509TrustManager() {
                        public void checkClientTrusted(X509Certificate[] chain, String authType) {}
                        public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                    }
            };
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, trustAll, new java.security.SecureRandom());
            HttpsURLConnection.setDefaultSSLSocketFactory(sc.getSocketFactory());
            HttpsURLConnection.setDefaultHostnameVerifier((h, s) -> true);
        } catch (Exception ignored) {
        }
    }
}
