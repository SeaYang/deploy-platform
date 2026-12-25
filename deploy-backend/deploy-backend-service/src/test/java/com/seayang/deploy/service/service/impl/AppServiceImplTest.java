package com.seayang.deploy.service.service.impl;

import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.dao.entity.App;
import com.seayang.deploy.dao.repository.AppRepository;
import com.seayang.deploy.facade.request.AppCreateRequest;
import com.seayang.deploy.facade.request.AppQueryRequest;
import com.seayang.deploy.facade.response.AppResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 应用服务单元测试（Mock Repository，聚焦业务规则）
 */
@ExtendWith(MockitoExtension.class)
class AppServiceImplTest {

    @Mock
    private AppRepository appRepository;

    @InjectMocks
    private AppServiceImpl appService;

    private App savedApp;

    @BeforeEach
    void setUp() {
        savedApp = new App();
        savedApp.setId(1L);
        savedApp.setAppName("order-service");
        savedApp.setProgrammingLanguage("Java");
    }

    @Test
    void createShouldTrimAndInsert() {
        AppCreateRequest request = new AppCreateRequest();
        request.setAppName("  order-service ");
        request.setProgrammingLanguage("  Java ");
        when(appRepository.selectByAppName("order-service")).thenReturn(null);
        when(appRepository.selectById(1L)).thenReturn(savedApp);
        when(appRepository.insert(any(App.class))).thenAnswer(inv -> {
            ((App) inv.getArgument(0)).setId(1L);
            return 1;
        });

        AppResponse response = appService.create(request);

        assertEquals("order-service", response.getAppName());
        assertEquals("Java", response.getProgrammingLanguage());
        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(appRepository).insert(captor.capture());
        assertEquals("order-service", captor.getValue().getAppName());
        assertEquals("Java", captor.getValue().getProgrammingLanguage());
    }

    @Test
    void createShouldStoreNullWhenLanguageBlank() {
        AppCreateRequest request = new AppCreateRequest();
        request.setAppName("user-service");
        request.setProgrammingLanguage("   ");
        when(appRepository.selectByAppName("user-service")).thenReturn(null);
        when(appRepository.insert(any(App.class))).thenReturn(1);
        when(appRepository.selectById(any())).thenReturn(null);

        appService.create(request);
        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(appRepository).insert(captor.capture());
        assertNull(captor.getValue().getProgrammingLanguage());
    }

    @Test
    void createShouldRejectDuplicateAppName() {
        AppCreateRequest request = new AppCreateRequest();
        request.setAppName("order-service");
        when(appRepository.selectByAppName("order-service")).thenReturn(savedApp);

        BusinessException ex = assertThrows(BusinessException.class, () -> appService.create(request));
        assertTrue(ex.getMessage().contains("order-service"));
        verify(appRepository, never()).insert(any(App.class));
    }

    @Test
    void createShouldRejectBlankAppName() {
        AppCreateRequest request = new AppCreateRequest();
        request.setAppName("   ");

        assertThrows(BusinessException.class, () -> appService.create(request));
        verify(appRepository, never()).insert(any(App.class));
    }

    @Test
    void createShouldRejectTooLongAppName() {
        AppCreateRequest request = new AppCreateRequest();
        request.setAppName("a".repeat(201));

        assertThrows(BusinessException.class, () -> appService.create(request));
        verify(appRepository, never()).insert(any(App.class));
    }

    @Test
    void createShouldRejectInvalidLanguage() {
        // 编程语言为枚举校验，不在枚举内的值（含框架名）应被拒绝，且不触达 Repository
        AppCreateRequest request = new AppCreateRequest();
        request.setAppName("user-service");
        request.setProgrammingLanguage("Node.js");

        BusinessException ex = assertThrows(BusinessException.class, () -> appService.create(request));
        assertTrue(ex.getMessage().contains("Node.js"));
        verify(appRepository, never()).insert(any(App.class));
        verify(appRepository, never()).selectByAppName(anyString());
    }

    @Test
    void createShouldAcceptAllEnumLanguages() {
        for (String lang : List.of("Java", "Go", "JavaScript")) {
            AppCreateRequest request = new AppCreateRequest();
            request.setAppName("app-" + lang);
            request.setProgrammingLanguage(lang);
            when(appRepository.selectByAppName("app-" + lang)).thenReturn(null);
            when(appRepository.insert(any(App.class))).thenReturn(1);
            when(appRepository.selectById(any())).thenReturn(null);

            appService.create(request);
        }
        verify(appRepository, times(3)).insert(any(App.class));
    }

    @Test
    void getByIdShouldThrowWhenNotExist() {
        when(appRepository.selectById(99L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> appService.getById(99L));
        assertThrows(BusinessException.class, () -> appService.getById(null));
    }

    @Test
    void getByAppNameShouldThrowWhenNotExist() {
        when(appRepository.selectByAppName("ghost")).thenReturn(null);

        assertThrows(BusinessException.class, () -> appService.getByAppName("ghost"));
    }

    @Test
    void pageShouldUseDefaultsAndMapRecords() {
        AppQueryRequest query = new AppQueryRequest();
        query.setPageNum(null);
        query.setPageSize(null);

        Page<App> page = new Page<>(1, 10);
        page.setRecords(List.of(savedApp));
        page.setTotal(1);
        when(appRepository.pageQuery(anyLong(), anyLong(), any())).thenReturn(page);

        PageResponse<AppResponse> result = appService.page(query);

        assertEquals(1, result.getTotal());
        assertEquals(1, result.getRecords().size());
        assertEquals("order-service", result.getRecords().get(0).getAppName());
    }

    @Test
    void pageShouldHandleEmptyResult() {
        AppQueryRequest query = new AppQueryRequest();
        Page<App> page = new Page<>(2, 10);
        page.setRecords(Collections.emptyList());
        page.setTotal(0);
        when(appRepository.pageQuery(anyLong(), anyLong(), any())).thenReturn(page);

        PageResponse<AppResponse> result = appService.page(query);

        assertEquals(0, result.getTotal());
        assertTrue(result.getRecords().isEmpty());
    }

    @Test
    void listOptionsShouldReturnAll() {
        when(appRepository.listByWrapper(any())).thenReturn(List.of(savedApp));

        List<AppResponse> options = appService.listOptions();

        assertEquals(1, options.size());
        assertEquals("order-service", options.get(0).getAppName());
    }
}
