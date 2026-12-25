package com.seayang.deploy.service.service.impl;

import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.dao.entity.Cluster;
import com.seayang.deploy.dao.repository.ClusterRepository;
import com.seayang.deploy.facade.request.ClusterCreateRequest;
import com.seayang.deploy.facade.request.ClusterQueryRequest;
import com.seayang.deploy.facade.response.ClusterResponse;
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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 集群服务单元测试（Mock Repository，聚焦业务规则）
 */
@ExtendWith(MockitoExtension.class)
class ClusterServiceImplTest {

    @Mock
    private ClusterRepository clusterRepository;

    @InjectMocks
    private ClusterServiceImpl clusterService;

    private Cluster savedCluster;

    @BeforeEach
    void setUp() {
        savedCluster = new Cluster();
        savedCluster.setId(1L);
        savedCluster.setCode("k8s-hz-a-prod-01");
        savedCluster.setType("kubernetes");
        savedCluster.setEnv("prod");
    }

    @Test
    void createShouldTrimCodeAndInsert() {
        ClusterCreateRequest request = new ClusterCreateRequest();
        request.setCode("  k8s-hz-a-prod-01 ");
        request.setType("kubernetes");
        request.setEnv("prod");
        when(clusterRepository.selectByCode("k8s-hz-a-prod-01")).thenReturn(null);
        when(clusterRepository.selectById(1L)).thenReturn(savedCluster);
        when(clusterRepository.insert(any(Cluster.class))).thenAnswer(inv -> {
            ((Cluster) inv.getArgument(0)).setId(1L);
            return 1;
        });

        ClusterResponse response = clusterService.create(request);

        assertEquals("k8s-hz-a-prod-01", response.getCode());
        assertEquals("kubernetes", response.getType());
        assertEquals("prod", response.getEnv());
        ArgumentCaptor<Cluster> captor = ArgumentCaptor.forClass(Cluster.class);
        verify(clusterRepository).insert(captor.capture());
        assertEquals("k8s-hz-a-prod-01", captor.getValue().getCode());
    }

    @Test
    void createShouldAcceptNonStandardCode() {
        // 决策 D4：code 不做格式校验，非空且长度 ≤ 200 即可
        ClusterCreateRequest request = new ClusterCreateRequest();
        request.setCode("c-1a2b3c");
        request.setType("vm");
        request.setEnv("test");
        when(clusterRepository.selectByCode("c-1a2b3c")).thenReturn(null);
        when(clusterRepository.insert(any(Cluster.class))).thenReturn(1);
        when(clusterRepository.selectById(any())).thenReturn(null);

        clusterService.create(request);
        verify(clusterRepository).insert(any(Cluster.class));
    }

    @Test
    void createShouldAcceptAllClusterTypes() {
        for (String type : List.of("kubernetes", "vm", "bare_metal")) {
            ClusterCreateRequest request = new ClusterCreateRequest();
            request.setCode("code-" + type);
            request.setType(type);
            request.setEnv("test");
            when(clusterRepository.selectByCode("code-" + type)).thenReturn(null);
            when(clusterRepository.insert(any(Cluster.class))).thenReturn(1);
            when(clusterRepository.selectById(any())).thenReturn(null);

            clusterService.create(request);
        }
        verify(clusterRepository, org.mockito.Mockito.times(3)).insert(any(Cluster.class));
    }

    @Test
    void createShouldRejectInvalidType() {
        ClusterCreateRequest request = new ClusterCreateRequest();
        request.setCode("k8s-hz-01");
        request.setType("k8s");
        request.setEnv("prod");

        BusinessException ex = assertThrows(BusinessException.class, () -> clusterService.create(request));
        assertTrue(ex.getMessage().contains("k8s"));
        verify(clusterRepository, never()).insert(any(Cluster.class));
    }

    @Test
    void createShouldRejectInvalidEnv() {
        ClusterCreateRequest request = new ClusterCreateRequest();
        request.setCode("k8s-hz-01");
        request.setType("kubernetes");
        request.setEnv("staging");

        BusinessException ex = assertThrows(BusinessException.class, () -> clusterService.create(request));
        assertTrue(ex.getMessage().contains("staging"));
        verify(clusterRepository, never()).insert(any(Cluster.class));
    }

    @Test
    void createShouldRejectDuplicateCode() {
        ClusterCreateRequest request = new ClusterCreateRequest();
        request.setCode("k8s-hz-a-prod-01");
        request.setType("kubernetes");
        request.setEnv("prod");
        when(clusterRepository.selectByCode("k8s-hz-a-prod-01")).thenReturn(savedCluster);

        assertThrows(BusinessException.class, () -> clusterService.create(request));
        verify(clusterRepository, never()).insert(any(Cluster.class));
    }

    @Test
    void createShouldRejectBlankCode() {
        ClusterCreateRequest request = new ClusterCreateRequest();
        request.setCode("  ");
        request.setType("kubernetes");
        request.setEnv("prod");

        assertThrows(BusinessException.class, () -> clusterService.create(request));
        verify(clusterRepository, never()).insert(any(Cluster.class));
    }

    @Test
    void createShouldRejectTooLongCode() {
        ClusterCreateRequest request = new ClusterCreateRequest();
        request.setCode("a".repeat(201));
        request.setType("kubernetes");
        request.setEnv("prod");

        assertThrows(BusinessException.class, () -> clusterService.create(request));
        verify(clusterRepository, never()).insert(any(Cluster.class));
    }

    @Test
    void getByIdAndCodeShouldThrowWhenNotExist() {
        when(clusterRepository.selectById(99L)).thenReturn(null);
        when(clusterRepository.selectByCode("ghost")).thenReturn(null);

        assertThrows(BusinessException.class, () -> clusterService.getById(99L));
        assertThrows(BusinessException.class, () -> clusterService.getById(null));
        assertThrows(BusinessException.class, () -> clusterService.getByCode("ghost"));
    }

    @Test
    void pageShouldMapRecords() {
        ClusterQueryRequest query = new ClusterQueryRequest();
        Page<Cluster> page = new Page<>(1, 10);
        page.setRecords(List.of(savedCluster));
        page.setTotal(1);
        when(clusterRepository.pageQuery(anyLong(), anyLong(), any())).thenReturn(page);

        PageResponse<ClusterResponse> result = clusterService.page(query);

        assertEquals(1, result.getTotal());
        assertEquals("k8s-hz-a-prod-01", result.getRecords().get(0).getCode());
        assertEquals("prod", result.getRecords().get(0).getEnv());
    }

    @Test
    void listOptionsShouldReturnAll() {
        when(clusterRepository.listByWrapper(any())).thenReturn(List.of(savedCluster));

        List<ClusterResponse> options = clusterService.listOptions(null);

        assertEquals(1, options.size());
        assertEquals("k8s-hz-a-prod-01", options.get(0).getCode());
    }
}
