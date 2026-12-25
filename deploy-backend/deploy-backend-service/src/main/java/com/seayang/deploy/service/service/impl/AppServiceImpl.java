package com.seayang.deploy.service.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.seayang.deploy.common.constants.AppConstants;
import com.seayang.deploy.common.constants.CommonConstants;
import com.seayang.deploy.common.enums.ProgrammingLanguageEnum;
import com.seayang.deploy.common.exception.BusinessException;
import com.seayang.deploy.common.util.ValidationUtil;
import com.seayang.deploy.dao.entity.App;
import com.seayang.deploy.dao.repository.AppRepository;
import com.seayang.deploy.facade.request.AppCreateRequest;
import com.seayang.deploy.facade.request.AppQueryRequest;
import com.seayang.deploy.facade.response.AppResponse;
import com.seayang.deploy.facade.response.PageResponse;
import com.seayang.deploy.service.service.AppService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 应用基础信息服务实现
 * <p>
 * 应用只新增、查询（决策 D7）：不提供修改与删除，app_name 为不可变业务键（决策 R1）。
 */
@Slf4j
@Service
public class AppServiceImpl implements AppService {

    @Autowired
    private AppRepository appRepository;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public AppResponse create(AppCreateRequest request) {
        String appName = ValidationUtil.checkBusinessKey(request.getAppName(),
                AppConstants.MSG_APP_NAME_REQUIRED, AppConstants.MSG_APP_NAME_TOO_LONG);
        // 编程语言可选；填了则必须是枚举内的值
        String programmingLanguage = ValidationUtil.normalizeNullable(request.getProgrammingLanguage());
        if (programmingLanguage != null && !ProgrammingLanguageEnum.isValidCode(programmingLanguage)) {
            throw new BusinessException(String.format(
                    AppConstants.MSG_PROGRAMMING_LANGUAGE_INVALID, programmingLanguage));
        }

        // 唯一性校验：app_name 在未删除记录中唯一（决策 R2）
        if (appRepository.selectByAppName(appName) != null) {
            throw new BusinessException(String.format(AppConstants.MSG_APP_NAME_DUPLICATED, appName));
        }

        App entity = new App();
        entity.setAppName(appName);
        entity.setProgrammingLanguage(programmingLanguage);
        appRepository.insert(entity);
        log.info("新增应用成功, appName={}, id={}", appName, entity.getId());
        return toResponse(appRepository.selectById(entity.getId()));
    }

    @Override
    public AppResponse getById(Long id) {
        if (id == null) {
            throw new BusinessException(AppConstants.MSG_APP_ID_REQUIRED);
        }
        App entity = appRepository.selectById(id);
        if (entity == null) {
            throw new BusinessException(AppConstants.MSG_APP_NOT_EXIST);
        }
        return toResponse(entity);
    }

    @Override
    public AppResponse getByAppName(String appName) {
        App entity = appRepository.selectByAppName(appName);
        if (entity == null) {
            throw new BusinessException(AppConstants.MSG_APP_NOT_EXIST);
        }
        return toResponse(entity);
    }

    @Override
    public PageResponse<AppResponse> page(AppQueryRequest query) {
        long pageNum = query.getPageNum() == null ? CommonConstants.DEFAULT_PAGE_NUM : query.getPageNum();
        long pageSize = query.getPageSize() == null ? CommonConstants.DEFAULT_PAGE_SIZE : query.getPageSize();

        // 先 trim 再判断，避免 wrapper 参数在条件为 false 时仍被求值导致 NPE
        String appName = trimToNull(query.getAppName());
        String programmingLanguage = trimToNull(query.getProgrammingLanguage());

        LambdaQueryWrapper<App> wrapper = new LambdaQueryWrapper<App>()
                .like(appName != null, App::getAppName, appName)
                .eq(programmingLanguage != null, App::getProgrammingLanguage, programmingLanguage)
                .orderByAsc(App::getAppName);
        IPage<App> pageResult = appRepository.pageQuery(pageNum, pageSize, wrapper);

        List<AppResponse> records = pageResult.getRecords().stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
        return PageResponse.of(records, pageResult.getTotal(), pageResult.getCurrent(),
                pageResult.getSize(), pageResult.getPages());
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    @Override
    public List<AppResponse> listOptions() {
        return appRepository.listByWrapper(new LambdaQueryWrapper<App>()
                        .orderByAsc(App::getAppName))
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    private AppResponse toResponse(App entity) {
        if (entity == null) {
            return null;
        }
        AppResponse response = new AppResponse();
        BeanUtils.copyProperties(entity, response);
        return response;
    }
}
