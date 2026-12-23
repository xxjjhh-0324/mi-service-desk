/* mi-service-desk 前端 API 封装：同源 Cookie 会话 + CSRF 头 + 统一错误提示。
   页面部署在 /mi-service-desk/ 下，接口基址用相对路径 api/v1。 */
(function (global) {
  'use strict';

  var BASE = 'api/v1';
  var csrfToken = null;

  function setCsrf(token) {
    if (token) csrfToken = token;
  }

  function request(method, path, body) {
    var options = {
      method: method,
      credentials: 'same-origin',
      headers: {}
    };
    if (body !== undefined) {
      options.headers['Content-Type'] = 'application/json';
      options.body = JSON.stringify(body);
    }
    if (method !== 'GET' && csrfToken) {
      options.headers['X-CSRF-Token'] = csrfToken;
    }
    return fetch(BASE + path, options).then(function (response) {
      return response.text().then(function (text) {
        var payload = null;
        if (text) {
          try { payload = JSON.parse(text); } catch (e) { payload = null; }
        }
        if (!response.ok || (payload && payload.code !== 0)) {
          var error = new Error((payload && payload.message) || ('请求失败（HTTP ' + response.status + '）'));
          error.status = response.status;
          error.code = payload ? payload.code : response.status;
          throw error;
        }
        return payload ? payload.data : null;
      });
    });
  }

  global.api = {
    setCsrf: setCsrf,
    get: function (path) { return request('GET', path); },
    post: function (path, body) { return request('POST', path, body); },

    login: function (username, password) {
      return request('POST', '/auth/login', { username: username, password: password })
        .then(function (data) { setCsrf(data.csrfToken); return data; });
    },
    logout: function () { return request('POST', '/auth/logout', {}); },
    me: function () {
      return request('GET', '/me').then(function (data) { setCsrf(data.csrfToken); return data; });
    },
    stores: function () { return request('GET', '/stores'); },
    services: function () { return request('GET', '/services'); },
    orders: function (query) { return request('GET', '/orders' + (query || '')); },
    order: function (id) { return request('GET', '/orders/' + id); },
    timeline: function (id) { return request('GET', '/orders/' + id + '/timeline'); },
    dispatchSuggestion: function (id) { return request('GET', '/orders/' + id + '/dispatch-suggestion'); },
    assign: function (id, body) { return request('POST', '/orders/' + id + '/assign', body); },
    transition: function (id, toStatus, note) {
      return request('POST', '/orders/' + id + '/status', { toStatus: toStatus, note: note || null });
    },
    parts: function (id, body) { return request('POST', '/orders/' + id + '/parts', body); },

    /* 仿真（管理员）：POST /admin/simulation/run，body 可省略字段用默认 */
    simulation: function (body) { return request('POST', '/admin/simulation/run', body || {}); },

    /* 顾客端：我的工单、预约、时段、评价 */
    myOrders: function () { return request('GET', '/orders/mine'); },
    appointments: function () { return request('GET', '/appointments'); },
    slots: function (storeId, date) {
      return request('GET', '/stores/' + storeId + '/slots?date=' + encodeURIComponent(date));
    },
    createAppointment: function (body) { return request('POST', '/appointments', body); },
    cancelAppointment: function (id) { return request('POST', '/appointments/' + id + '/cancel', {}); },
    appointment: function (id) { return request('GET', '/appointments/' + id); },
    rescheduleAppointment: function (id, slotStart) {
      return request('POST', '/appointments/' + id + '/reschedule', { slotStart: slotStart });
    },
    checkInAppointment: function (id) { return request('POST', '/appointments/' + id + '/check-in', {}); },

    /* 管理端：备件门店库存（技师本店 / 店长 / 管理员） */
    adminParts: function (storeId) { return request('GET', '/admin/parts?storeId=' + encodeURIComponent(storeId)); },
    /* 指标看板（店长 / 管理员） */
    dashboardSummary: function (date) {
      return request('GET', '/dashboard/summary' + (date ? '?date=' + encodeURIComponent(date) : ''));
    },
    feedback: function (id) { return request('GET', '/orders/' + id + '/feedback'); },
    submitFeedback: function (id, body) { return request('POST', '/orders/' + id + '/feedback', body); }
  };
})(window);
