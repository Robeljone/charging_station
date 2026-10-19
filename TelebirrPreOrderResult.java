package com.jeeplus.modules.api.utils.telebirr;

/**
 * Telebirr 预下单结果，返回给 App 拉起支付。
 */
public class TelebirrPreOrderResult {
    private String orderNum;
    private String receiveCode;
    private String prepayId;
    private String checkoutUrl;
    private String merchantAppId;
    private String merchantCode;
    private String payChannel = "telebirr";
    /** h5 | inapp */
    private String integrationMode;

    public String getOrderNum() { return orderNum; }
    public void setOrderNum(String orderNum) { this.orderNum = orderNum; }
    public String getReceiveCode() { return receiveCode; }
    public void setReceiveCode(String receiveCode) { this.receiveCode = receiveCode; }
    public String getPrepayId() { return prepayId; }
    public void setPrepayId(String prepayId) { this.prepayId = prepayId; }
    public String getCheckoutUrl() { return checkoutUrl; }
    public void setCheckoutUrl(String checkoutUrl) { this.checkoutUrl = checkoutUrl; }
    public String getMerchantAppId() { return merchantAppId; }
    public void setMerchantAppId(String merchantAppId) { this.merchantAppId = merchantAppId; }
    public String getMerchantCode() { return merchantCode; }
    public void setMerchantCode(String merchantCode) { this.merchantCode = merchantCode; }
    public String getPayChannel() { return payChannel; }
    public void setPayChannel(String payChannel) { this.payChannel = payChannel; }
    public String getIntegrationMode() { return integrationMode; }
    public void setIntegrationMode(String integrationMode) { this.integrationMode = integrationMode; }
}
