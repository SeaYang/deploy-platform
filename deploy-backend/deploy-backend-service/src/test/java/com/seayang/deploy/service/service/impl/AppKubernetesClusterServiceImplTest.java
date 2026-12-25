package com.seayang.deploy.service.service.impl;

import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.dao.entity.AppKubernetesCluster;
import com.seayang.deploy.dao.entity.AppKubernetesClusterDetail;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.repository.AppKubernetesClusterRepository;
import com.seayang.deploy.dao.repository.AppRepository;
import com.seayang.deploy.dao.repository.ClusterRepository;
import com.seayang.deploy.facade.request.AppKubernetesClusterCreateRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterQueryRequest;
import com.seayang.deploy.facade.request.AppKubernetesClusterUpdateRequest;
import com.seayang.deploy.facade.response.AppKubernetesClusterResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 应用-K8s 集群关联服务单元测试（Mock Repository，聚焦业务规则 R2 / R3 / R5 / R8）
 */
@ExtendWith(MockitoExtension.class)
class AppKubernetesClusterServiceImplTest {

    @Mock
    private AppKubernetesClusterRepository relationRepository;

    @Mock
    private AppRepository appRepository;

    @Mock
    private ClusterRepository clusterRepository;

    @InjectMocks
    private AppKubernetesClusterServiceImpl service;

    private Cluster k8sCluster;
    private Cluster vmCluster;

    @BeforeEach
    void setUp() {
        k8sCluster = new Cluster();
        k8sCluster.setId(1L);
        k8sCluster.setCode("k8s-hz-a-prod-01");
        k8sCluster.setType("kubernetes");
        k8sCluster.setEnv("prod");

        vmCluster = new Cluster();
        vmCluster.setId(2L);
        vmCluster.setCode("vm-hz-a-test-01");
        vmCluster.setType("vm");
        vmCluster.setEnv("test");
    }

    private AppKubernetesClusterCreateRequest validCreateRequest() {
        AppKubernetesClusterCreateRequest request = new AppKubernetesClusterCreateRequest();
        request.setAppName("order-service");
        request.setClusterCode("k8s-hz-a-prod-01");
        request.setRequestsCpu("500m");
        request.setRequestsMemory("512Mi");
        request.setLimitsCpu("2");
        request.setLimitsMemory("2Gi");
        request.setReplicas(3);
        return request;
    }

    private AppKubernetesClusterDetail detail() {
        AppKubernetesClusterDetail detail = new AppKubernetesClusterDetail();
        detail.setId(10L);
        detail.setAppName("order-service");
        detail.setClusterCode("k8s-hz-a-prod-01");
        detail.setRequestsCpu("500m");
        detail.setRequestsMemory("512Mi");
        detail.setLimitsCpu("2");
        detail.setLimitsMemory("2Gi");
        detail.setReplicas(3);
        detail.setClusterType("kubernetes");
        detail.setClusterEnv("prod");
        return detail;
    }

    // ===== 新增 =====

    @Test
    void createShouldInsertWithTrimmedKeysAndSpec() {
        AppKubernetesClusterCreateRequest request = validCreateRequest();
        request.setAppName("  order-service ");
        request.setClusterCode(" k8s-hz-a-prod-01 ");
        request.setRequestsCpu(" 500m ");

        when(appRepository.selectByAppName("order-service")).thenReturn(new com.seayang.deploy.dao.entity.App());
        when(clusterRepository.selectByCode("k8s-hz-a-prod-01")).thenReturn(k8sCluster);
        when(relationRepository.selectByAppNameAndClusterCode("order-service", "k8s-hz-a-prod-01")).thenReturn(null);
        when(relationRepository.insert(any(AppKubernetesCluster.class))).thenAnswer(inv -> {
            ((AppKubernetesCluster) inv.getArgument(0)).setId(10L);
            return 1;
        });
        when(relationRepository.selectDetailById(10L)).thenReturn(detail());

        AppKubernetesClusterResponse response = service.create(request);

        assertEquals("order-service", response.getAppName());
        assertEquals("k8s-hz-a-prod-01", response.getClusterCode());
        assertEquals("500m", response.getRequestsCpu());
        assertEquals("prod", response.getClusterEnv());
        assertEquals("kubernetes", response.getClusterType());
        ArgumentCaptor<AppKubernetesCluster> captor = ArgumentCaptor.forClass(AppKubernetesCluster.class);
        verify(relationRepository).insert(captor.capture());
        assertEquals("500m", captor.getValue().getRequestsCpu());
        assertEquals(3, captor.getValue().getReplicas());
    }

    @Test
    void createShouldRejectWhenAppNotExist() {
        AppKubernetesClusterCreateRequest request = validCreateRequest();
        when(appRepository.selectByAppName("order-service")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(request));
        assertTrue(ex.getMessage().contains("order-service"));
        verify(relationRepository, never()).insert(any(AppKubernetesCluster.class));
    }

    @Test
    void createShouldRejectWhenClusterNotExist() {
        AppKubernetesClusterCreateRequest request = validCreateRequest();
        when(appRepository.selectByAppName("order-service")).thenReturn(new com.seayang.deploy.dao.entity.App());
        when(clusterRepository.selectByCode("k8s-hz-a-prod-01")).thenReturn(null);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(request));
        assertTrue(ex.getMessage().contains("k8s-hz-a-prod-01"));
        verify(relationRepository, never()).insert(any(AppKubernetesCluster.class));
    }

    @Test
    void createShouldRejectNonKubernetesCluster() {
        AppKubernetesClusterCreateRequest request = validCreateRequest();
        request.setClusterCode("vm-hz-a-test-01");
        when(appRepository.selectByAppName("order-service")).thenReturn(new com.seayang.deploy.dao.entity.App());
        when(clusterRepository.selectByCode("vm-hz-a-test-01")).thenReturn(vmCluster);

        BusinessException ex = assertThrows(BusinessException.class, () -> service.create(request));
        assertTrue(ex.getMessage().contains("vm"));
        verify(relationRepository, never()).insert(any(AppKubernetesCluster.class));
    }

    @Test
    void createShouldRejectDuplicateRelation() {
        AppKubernetesClusterCreateRequest request = validCreateRequest();
        when(appRepository.selectByAppName("order-service")).thenReturn(new com.seayang.deploy.dao.entity.App());
        when(clusterRepository.selectByCode("k8s-hz-a-prod-01")).thenReturn(k8sCluster);
        when(relationRepository.selectByAppNameAndClusterCode("order-service", "k8s-hz-a-prod-01"))
                .thenReturn(new AppKubernetesCluster());

        assertThrows(BusinessException.class, () -> service.create(request));
        verify(relationRepository, never()).insert(any(AppKubernetesCluster.class));
    }

    @Test
    void createShouldRequireAllSpecFields() {
        // 决策 R8：五个规格字段全部必填，缺一不可
        String[][] missing = {
                {null, "512Mi", "2", "2Gi"},
                {"500m", null, "2", "2Gi"},
                {"500m", "512Mi", null, "2Gi"},
                {"500m", "512Mi", "2", null},
                {"500m", "512Mi", "2", "2Gi"},
        };
        for (String[] spec : missing) {
            AppKubernetesClusterCreateRequest request = validCreateRequest();
            request.setRequestsCpu(spec[0]);
            request.setRequestsMemory(spec[1]);
            request.setLimitsCpu(spec[2]);
            request.setLimitsMemory(spec[3]);
            if (spec[0] != null && spec[1] != null && spec[2] != null && spec[3] != null) {
                request.setReplicas(null);
            }
            when(appRepository.selectByAppName("order-service")).thenReturn(new com.seayang.deploy.dao.entity.App());
            when(clusterRepository.selectByCode("k8s-hz-a-prod-01")).thenReturn(k8sCluster);
            when(relationRepository.selectByAppNameAndClusterCode("order-service", "k8s-hz-a-prod-01")).thenReturn(null);

            assertThrows(BusinessException.class, () -> service.create(request),
                    "缺失字段应被拒绝: " + String.join("/", String.valueOf(spec[0]), String.valueOf(spec[1]),
                            String.valueOf(spec[2]), String.valueOf(spec[3])));
        }
        verify(relationRepository, never()).insert(any(AppKubernetesCluster.class));
    }

    @Test
    void createShouldRejectInvalidQuantityAndNegativeReplicas() {
        when(appRepository.selectByAppName("order-service")).thenReturn(new com.seayang.deploy.dao.entity.App());
        when(clusterRepository.selectByCode("k8s-hz-a-prod-01")).thenReturn(k8sCluster);
        when(relationRepository.selectByAppNameAndClusterCode("order-service", "k8s-hz-a-prod-01")).thenReturn(null);

        AppKubernetesClusterCreateRequest badQuantity = validCreateRequest();
        badQuantity.setRequestsCpu("500mm");
        assertThrows(BusinessException.class, () -> service.create(badQuantity));

        AppKubernetesClusterCreateRequest badReplicas = validCreateRequest();
        badReplicas.setReplicas(-1);
        assertThrows(BusinessException.class, () -> service.create(badReplicas));

        // replicas = 0 合法（缩容到 0）
        AppKubernetesClusterCreateRequest zeroReplicas = validCreateRequest();
        zeroReplicas.setReplicas(0);
        when(relationRepository.insert(any(AppKubernetesCluster.class))).thenReturn(1);
        when(relationRepository.selectDetailById(any())).thenReturn(null);
        service.create(zeroReplicas);
        verify(relationRepository).insert(any(AppKubernetesCluster.class));
    }

    // ===== 修改 =====

    @Test
    void updateShouldOnlyUpdateSpecFields() {
        AppKubernetesCluster existing = new AppKubernetesCluster();
        existing.setId(10L);
        existing.setAppName("order-service");
        existing.setClusterCode("k8s-hz-a-prod-01");
        when(relationRepository.selectById(10L)).thenReturn(existing);
        when(relationRepository.selectDetailById(10L)).thenReturn(detail());

        AppKubernetesClusterUpdateRequest request = new AppKubernetesClusterUpdateRequest();
        request.setId(10L);
        request.setRequestsCpu("1");
        request.setRequestsMemory("1Gi");
        request.setLimitsCpu("4");
        request.setLimitsMemory("4Gi");
        request.setReplicas(5);

        service.update(request);

        ArgumentCaptor<AppKubernetesCluster> captor = ArgumentCaptor.forClass(AppKubernetesCluster.class);
        verify(relationRepository).updateById(captor.capture());
        AppKubernetesCluster updated = captor.getValue();
        assertEquals(10L, updated.getId());
        assertEquals("1", updated.getRequestsCpu());
        assertEquals("1Gi", updated.getRequestsMemory());
        assertEquals("4", updated.getLimitsCpu());
        assertEquals("4Gi", updated.getLimitsMemory());
        assertEquals(5, updated.getReplicas());
        // 业务键不参与更新（决策 R1）：更新对象上不应携带 app_name / cluster_code
        assertEquals(null, updated.getAppName());
        assertEquals(null, updated.getClusterCode());
    }

    @Test
    void updateShouldThrowWhenNotExist() {
        when(relationRepository.selectById(99L)).thenReturn(null);

        AppKubernetesClusterUpdateRequest request = new AppKubernetesClusterUpdateRequest();
        request.setId(99L);
        assertThrows(BusinessException.class, () -> service.update(request));

        request.setId(null);
        assertThrows(BusinessException.class, () -> service.update(request));
        verify(relationRepository, never()).updateById(any(AppKubernetesCluster.class));
    }

    @Test
    void updateShouldRequireAllSpecFields() {
        AppKubernetesCluster existing = new AppKubernetesCluster();
        existing.setId(10L);
        when(relationRepository.selectById(10L)).thenReturn(existing);

        AppKubernetesClusterUpdateRequest request = new AppKubernetesClusterUpdateRequest();
        request.setId(10L);
        request.setRequestsCpu("1");
        request.setRequestsMemory("1Gi");
        request.setLimitsCpu("4");
        request.setLimitsMemory("4Gi");
        request.setReplicas(null);

        assertThrows(BusinessException.class, () -> service.update(request));
        verify(relationRepository, never()).updateById(any(AppKubernetesCluster.class));
    }

    // ===== 解除 =====

    @Test
    void deleteShouldLogicDeleteExisting() {
        AppKubernetesCluster existing = new AppKubernetesCluster();
        existing.setId(10L);
        existing.setAppName("order-service");
        existing.setClusterCode("k8s-hz-a-prod-01");
        when(relationRepository.selectById(10L)).thenReturn(existing);
        when(relationRepository.deleteById(10L)).thenReturn(1);

        service.deleteById(10L);

        verify(relationRepository).deleteById(10L);
    }

    @Test
    void deleteShouldThrowWhenNotExist() {
        when(relationRepository.selectById(99L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.deleteById(99L));
        assertThrows(BusinessException.class, () -> service.deleteById(null));
        verify(relationRepository, never()).deleteById(anyLong());
    }

    // ===== 查询 =====

    @Test
    void getByIdShouldUseJoinQueryAndExposeClusterEnv() {
        when(relationRepository.selectDetailById(10L)).thenReturn(detail());

        AppKubernetesClusterResponse response = service.getById(10L);

        assertEquals("prod", response.getClusterEnv());
        assertEquals("kubernetes", response.getClusterType());
    }

    @Test
    void getByIdShouldThrowWhenClusterLogicallyDeleted() {
        // 决策 R6：所属集群已逻辑删除时，JOIN 查不到，视为关联不存在
        when(relationRepository.selectDetailById(10L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.getById(10L));
    }

    @Test
    void pageShouldPassTrimmedFilters() {
        AppKubernetesClusterQueryRequest query = new AppKubernetesClusterQueryRequest();
        query.setAppName(" order-service ");
        query.setClusterCode(null);
        query.setEnv("  ");
        Page<AppKubernetesClusterDetail> page = new Page<>(1, 10);
        page.setRecords(List.of(detail()));
        page.setTotal(1);
        when(relationRepository.pageDetail(1, 10, "order-service", null, null)).thenReturn(page);

        PageResponse<AppKubernetesClusterResponse> result = service.page(query);

        assertEquals(1, result.getTotal());
        assertEquals("prod", result.getRecords().get(0).getClusterEnv());
    }

    @Test
    void listByAppNameAndClusterShouldRequireKey() {
        AppKubernetesClusterQueryRequest query = new AppKubernetesClusterQueryRequest();
        assertThrows(BusinessException.class, () -> service.listByAppName(" "));
        assertThrows(BusinessException.class, () -> service.listByClusterCode(""));

        when(relationRepository.listDetail("order-service", null, null)).thenReturn(List.of(detail()));
        when(relationRepository.listDetail(null, "k8s-hz-a-prod-01", null)).thenReturn(List.of(detail()));

        assertEquals(1, service.listByAppName(" order-service ").size());
        assertEquals(1, service.listByClusterCode("k8s-hz-a-prod-01").size());
        verify(relationRepository).listDetail(eq("order-service"), isNull(), isNull());
        verify(relationRepository).listDetail(isNull(), eq("k8s-hz-a-prod-01"), isNull());
    }
}
