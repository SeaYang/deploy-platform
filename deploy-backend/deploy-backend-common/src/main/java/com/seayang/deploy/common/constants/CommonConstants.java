package com.seayang.deploy.common.constants;

/**
 * 公共常量
 */
public final class CommonConstants {

    private CommonConstants() {
    }

    /** 应用 ID */
    public static final String APP_ID = "deploy-backend";

    /** 应用版本 */
    public static final String APP_VERSION = "1.0.0";

    /** 默认页码（从 1 开始） */
    public static final int DEFAULT_PAGE_NUM = 1;

    /** 默认每页条数 */
    public static final int DEFAULT_PAGE_SIZE = 10;

    /** 每页最大条数（防止一次拉取过多数据） */
    public static final int MAX_PAGE_SIZE = 200;

    /** 业务键最大长度（app_name / code / cluster_code 均为 VARCHAR(200)） */
    public static final int MAX_BUSINESS_KEY_LENGTH = 200;
}
