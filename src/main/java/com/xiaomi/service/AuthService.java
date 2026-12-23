package com.xiaomi.service;

import com.xiaomi.model.CurrentUser;

import java.util.Optional;

/** 登录鉴权服务接口，实现见 AuthServiceImpl。 */
public interface AuthService {

    Optional<CurrentUser> login(String username, String password);
}
