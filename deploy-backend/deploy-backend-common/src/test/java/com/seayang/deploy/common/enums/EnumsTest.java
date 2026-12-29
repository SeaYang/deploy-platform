package com.seayang.deploy.common.enums;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 枚举 code 解析测试（数据库存储 code 字符串，需与 sql 注释保持一致）
 */
class EnumsTest {

    @Test
    void clusterTypeCodes() {
        assertEquals("kubernetes", ClusterTypeEnum.KUBERNETES.getCode());
        assertEquals("vm", ClusterTypeEnum.VM.getCode());
        assertEquals("bare_metal", ClusterTypeEnum.BARE_METAL.getCode());
    }

    @Test
    void clusterTypeOfCode() {
        assertEquals(ClusterTypeEnum.KUBERNETES, ClusterTypeEnum.ofCode("kubernetes"));
        assertEquals(ClusterTypeEnum.VM, ClusterTypeEnum.ofCode("vm"));
        assertEquals(ClusterTypeEnum.BARE_METAL, ClusterTypeEnum.ofCode("bare_metal"));
        assertNull(ClusterTypeEnum.ofCode("Kubernetes"));
        assertNull(ClusterTypeEnum.ofCode(null));
        assertNull(ClusterTypeEnum.ofCode(""));
    }

    @Test
    void clusterTypeIsValidCode() {
        assertTrue(ClusterTypeEnum.isValidCode("kubernetes"));
        assertFalse(ClusterTypeEnum.isValidCode("k8s"));
        assertFalse(ClusterTypeEnum.isValidCode(null));
    }

    @Test
    void envCodes() {
        assertEquals("test", EnvEnum.TEST.getCode());
        assertEquals("prod", EnvEnum.PROD.getCode());
    }

    @Test
    void envOfCode() {
        assertEquals(EnvEnum.TEST, EnvEnum.ofCode("test"));
        assertEquals(EnvEnum.PROD, EnvEnum.ofCode("prod"));
        assertNull(EnvEnum.ofCode("TEST"));
        assertNull(EnvEnum.ofCode("dev"));
        assertNull(EnvEnum.ofCode(null));
    }

    @Test
    void envIsValidCode() {
        assertTrue(EnvEnum.isValidCode("test"));
        assertTrue(EnvEnum.isValidCode("prod"));
        assertFalse(EnvEnum.isValidCode("staging"));
        assertFalse(EnvEnum.isValidCode(null));
    }

    @Test
    void programmingLanguageCodes() {
        // code 即语言显示名（与 DB 存储值一致，首字母大写）
        assertEquals("Java", ProgrammingLanguageEnum.JAVA.getCode());
        assertEquals("Go", ProgrammingLanguageEnum.GO.getCode());
        assertEquals("JavaScript", ProgrammingLanguageEnum.JAVASCRIPT.getCode());
    }

    @Test
    void programmingLanguageOfCode() {
        assertEquals(ProgrammingLanguageEnum.JAVA, ProgrammingLanguageEnum.ofCode("Java"));
        assertEquals(ProgrammingLanguageEnum.GO, ProgrammingLanguageEnum.ofCode("Go"));
        assertEquals(ProgrammingLanguageEnum.JAVASCRIPT, ProgrammingLanguageEnum.ofCode("JavaScript"));
        // 大小写敏感；框架 / 运行时名不在枚举内
        assertNull(ProgrammingLanguageEnum.ofCode("java"));
        assertNull(ProgrammingLanguageEnum.ofCode("Node.js"));
        assertNull(ProgrammingLanguageEnum.ofCode(null));
    }

    @Test
    void misfirePolicyCodes() {
        // 与 cron_job.misfire_policy 字段注释保持一致
        assertEquals("fire_now", MisfirePolicyEnum.FIRE_NOW.getCode());
        assertEquals("fire_once", MisfirePolicyEnum.FIRE_ONCE.getCode());
        assertEquals("skip", MisfirePolicyEnum.SKIP.getCode());
    }

    @Test
    void misfirePolicyOfCode() {
        assertEquals(MisfirePolicyEnum.FIRE_NOW, MisfirePolicyEnum.ofCode("fire_now"));
        assertEquals(MisfirePolicyEnum.FIRE_ONCE, MisfirePolicyEnum.ofCode("fire_once"));
        assertEquals(MisfirePolicyEnum.SKIP, MisfirePolicyEnum.ofCode("skip"));
        assertNull(MisfirePolicyEnum.ofCode("FIRE_NOW"));
        assertNull(MisfirePolicyEnum.ofCode("retry"));
        assertNull(MisfirePolicyEnum.ofCode(null));
    }

    @Test
    void misfirePolicyIsValidCode() {
        assertTrue(MisfirePolicyEnum.isValidCode("skip"));
        assertFalse(MisfirePolicyEnum.isValidCode("ignore"));
        assertFalse(MisfirePolicyEnum.isValidCode(""));
        assertFalse(MisfirePolicyEnum.isValidCode(null));
    }
}
