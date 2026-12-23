package com.xiaomi.service;

import com.xiaomi.dao.UserDao;
import com.xiaomi.infra.PasswordHasher;
import com.xiaomi.model.CurrentUser;

import java.util.Optional;

/**
 * 登录校验。只做用户名密码验证，会话由 web 层管理。
 */
public class AuthServiceImpl implements AuthService {

    private final UserDao userDao;

    public AuthServiceImpl(UserDao userDao) {
        this.userDao = userDao;
    }

    public Optional<CurrentUser> login(String username, String password) {
        return userDao.findByUsername(username)
                .filter(user -> user.active() && PasswordHasher.verify(password, user.passwordHash()))
                .map(user -> new CurrentUser(user.id(), user.username(), user.displayName(), user.role()));
    }
}