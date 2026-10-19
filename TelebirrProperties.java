package com.jeeplus.modules.api.utils.telebirr;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Telebirr 支付配置（application-*.yml → telebirr.*）
 * 填入 Portal 申请参数后即可切换沙箱/生产。
 */
@Component
@ConfigurationProperties(prefix = "telebirr")
public class TelebirrProperties {

    /** 总开关 */
    private boolean enabled = false;
    /** sandbox | production */
    private String mode = "sandbox";
    /** inapp | h5 —— 默认 h5（WebView，标准基座可跑）；inapp 需原生 SDK */
    private String integrationMode = "h5";

    private String baseUrl = "https://developerportal.ethiotelebirr.et:38443/apiaccess/payment/gateway";
    private String webUrl = "https://developerportal.ethiotelebirr.et:38443/payment/web/paygate?";

    private String fabricAppId = "";
    private String appSecret = "";
    private String merchantAppId = "";
    private String merchantCode = "";

    private String privateKeyPath = "classpath:telebirr/merchant_private.pem";
    private String publicKeyPath = "classpath:telebirr/telebirr_public.pem";

    private String notifyUrl = "";
    private String returnAppAndroid = "com.swotech.charging";
    private String returnAppIos = "com.swotech.charging";
    private String returnUrl = "";

    private String timeoutExpress = "120m";
    private String currency = "ETB";
    private String signType = "SHA256WithRSA";
    private String version = "1.0";
    private String tradeTypeInapp = "Cross-App";
    private String tradeTypeH5 = "Checkout";
    private String businessType = "BuyGoods";
    private long tokenCacheSeconds = 3300;

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getMode() { return mode; }
    public void setMode(String mode) { this.mode = mode; }
    public String getIntegrationMode() { return integrationMode; }
    public void setIntegrationMode(String integrationMode) { this.integrationMode = integrationMode; }
    public boolean isInappMode() { return "inapp".equalsIgnoreCase(integrationMode); }
    public boolean isH5Mode() { return !isInappMode(); }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public String getWebUrl() { return webUrl; }
    public void setWebUrl(String webUrl) { this.webUrl = webUrl; }
    public String getFabricAppId() { return fabricAppId; }
    public void setFabricAppId(String fabricAppId) { this.fabricAppId = fabricAppId; }
    public String getAppSecret() { return appSecret; }
    public void setAppSecret(String appSecret) { this.appSecret = appSecret; }
    public String getMerchantAppId() { return merchantAppId; }
    public void setMerchantAppId(String merchantAppId) { this.merchantAppId = merchantAppId; }
    public String getMerchantCode() { return merchantCode; }
    public void setMerchantCode(String merchantCode) { this.merchantCode = merchantCode; }
    public String getPrivateKeyPath() { return privateKeyPath; }
    public void setPrivateKeyPath(String privateKeyPath) { this.privateKeyPath = privateKeyPath; }
    public String getPublicKeyPath() { return publicKeyPath; }
    public void setPublicKeyPath(String publicKeyPath) { this.publicKeyPath = publicKeyPath; }
    public String getNotifyUrl() { return notifyUrl; }
    public void setNotifyUrl(String notifyUrl) { this.notifyUrl = notifyUrl; }
    public String getReturnAppAndroid() { return returnAppAndroid; }
    public void setReturnAppAndroid(String returnAppAndroid) { this.returnAppAndroid = returnAppAndroid; }
    public String getReturnAppIos() { return returnAppIos; }
    public void setReturnAppIos(String returnAppIos) { this.returnAppIos = returnAppIos; }
    public String getReturnUrl() { return returnUrl; }
    public void setReturnUrl(String returnUrl) { this.returnUrl = returnUrl; }
    public String getTimeoutExpress() { return timeoutExpress; }
    public void setTimeoutExpress(String timeoutExpress) { this.timeoutExpress = timeoutExpress; }
    public String getCurrency() { return currency; }
    public void setCurrency(String currency) { this.currency = currency; }
    public String getSignType() { return signType; }
    public void setSignType(String signType) { this.signType = signType; }
    public String getVersion() { return version; }
    public void setVersion(String version) { this.version = version; }
    public String getTradeTypeInapp() { return tradeTypeInapp; }
    public void setTradeTypeInapp(String tradeTypeInapp) { this.tradeTypeInapp = tradeTypeInapp; }
    public String getTradeTypeH5() { return tradeTypeH5; }
    public void setTradeTypeH5(String tradeTypeH5) { this.tradeTypeH5 = tradeTypeH5; }
    public String getBusinessType() { return businessType; }
    public void setBusinessType(String businessType) { this.businessType = businessType; }
    public long getTokenCacheSeconds() { return tokenCacheSeconds; }
    public void setTokenCacheSeconds(long tokenCacheSeconds) { this.tokenCacheSeconds = tokenCacheSeconds; }
}
