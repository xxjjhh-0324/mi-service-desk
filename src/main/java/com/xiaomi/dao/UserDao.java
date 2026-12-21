package com.xiaomi.dao;

import com.xiaomi.model.UserAccount;

import java.util.Optional;

/** 用户账号数据访问接口，JDBC 实现见 UserDaoImpl。 */
public interface UserDao {

    Optional<UserAccount> findByUsername(String username);

    Optional<UserAccount> findById(long id);
}