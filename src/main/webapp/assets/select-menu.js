/* ===== 自定义下拉二级菜单：基于原生 select 增强（保留取值/change 事件/表单语义），把系统灰白菜单换成与整体一致的磨砂玻璃浮层 ===== */
(function () {
  'use strict';

  var openSel = null, menu = null, actIdx = -1;
  var CK_SVG = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg>';

  function enhance(sel) {
    if (!sel || sel.tagName !== 'SELECT' || sel.classList.contains('ms-enhanced')) return;
    sel.classList.add('ms-enhanced');
    sel.setAttribute('aria-haspopup', 'listbox');
    sel.setAttribute('aria-expanded', 'false');
  }

  function enhanceAll(root) {
    var scope = root || document;
    if (scope.tagName === 'SELECT') enhance(scope);
    var list = scope.querySelectorAll ? scope.querySelectorAll('select') : [];
    for (var i = 0; i < list.length; i++) enhance(list[i]);
  }

  function clearOpenState() {
    if (openSel) {
      openSel.classList.remove('is-open');
      openSel.setAttribute('aria-expanded', 'false');
      var host = openSel.closest ? openSel.closest('.pill') : null;
      if (host) host.classList.remove('is-open');
    }
  }

  function closeMenu() {
    clearOpenState();
    if (menu && menu.parentNode) menu.parentNode.removeChild(menu);
    menu = null; openSel = null; actIdx = -1;
  }

  function rows() {
    if (!menu) return [];
    return menu.querySelectorAll('.sms-opt');
  }

  function syncAct(scroll) {
    var rs = rows();
    for (var i = 0; i < rs.length; i++) {
      var on = String(actIdx) === rs[i].getAttribute('data-i');
      rs[i].classList.toggle('is-act', on);
      if (on && scroll && rs[i].scrollIntoView) {
        try { rs[i].scrollIntoView({ block: 'nearest' }); } catch (e) { rs[i].scrollIntoView(false); }
      }
    }
  }

  function move(d) {
    if (!openSel || !menu) return;
    var opts = openSel.options, n = opts.length, i = actIdx;
    for (var step = 0; step < n; step++) {
      i = (i + d + n) % n;
      if (!opts[i].disabled) { actIdx = i; break; }
    }
    syncAct(true);
  }

  function openMenu(sel) {
    closeMenu();
    enhance(sel);
    var opts = sel.options, i;
    menu = document.createElement('div');
    menu.className = 'sms-menu';
    menu.setAttribute('role', 'listbox');
    menu.setAttribute('aria-label', sel.getAttribute('aria-label') || '选项');
    var any = false, selIdx = -1;
    for (i = 0; i < opts.length; i++) {
      var o = opts[i];
      if (o.hidden) continue;
      any = true;
      var row = document.createElement('div');
      row.className = 'sms-opt' + (o.disabled ? ' is-dis' : '') + (o.selected ? ' is-sel' : '');
      row.setAttribute('role', 'option');
      row.setAttribute('data-i', i);
      row.setAttribute('aria-selected', o.selected ? 'true' : 'false');
      if (o.disabled) row.setAttribute('aria-disabled', 'true');
      var ck = document.createElement('span');
      ck.className = 'sms-ck';
      ck.innerHTML = CK_SVG;
      var tx = document.createElement('span');
      tx.className = 'sms-txt';
      tx.textContent = o.text;
      row.appendChild(ck);
      row.appendChild(tx);
      menu.appendChild(row);
      if (o.selected) selIdx = i;
    }
    if (!any) {
      var em = document.createElement('div');
      em.className = 'sms-empty';
      em.textContent = '暂无可选项';
      menu.appendChild(em);
    }
    var r = sel.getBoundingClientRect();
    var vw = window.innerWidth, vh = window.innerHeight;
    menu.style.minWidth = Math.max(120, Math.min(Math.round(r.width), vw - 16)) + 'px';
    document.body.appendChild(menu);
    var mw = menu.offsetWidth, mh = menu.offsetHeight;
    var left = Math.max(8, Math.min(r.left, vw - mw - 8));
    var below = vh - r.bottom - 8, above = r.top - 8;
    var up = (below < mh + 6) && (above > below);
    var top = up ? Math.max(8, r.top - mh - 6) : Math.min(r.bottom + 6, Math.max(8, vh - mh - 8));
    menu.style.left = Math.round(left) + 'px';
    menu.style.top = Math.round(top) + 'px';
    if (up) menu.classList.add('is-up');

    openSel = sel; actIdx = selIdx;
    sel.classList.add('is-open');
    sel.setAttribute('aria-expanded', 'true');
    var host = sel.closest ? sel.closest('.pill') : null;
    if (host) host.classList.add('is-open');
    if (actIdx >= 0) syncAct(false);
    try { sel.focus({ preventScroll: true }); } catch (e) { try { sel.focus(); } catch (e2) {} }
  }

  function choose(i) {
    if (!openSel) return;
    var sel = openSel;
    var o = sel.options[i];
    if (!o || o.disabled) return;
    var changed = sel.value !== o.value;
    if (changed) sel.value = o.value;
    closeMenu();
    if (changed) {
      var ev;
      try { ev = new Event('change', { bubbles: true }); }
      catch (e) { ev = document.createEvent('Event'); ev.initEvent('change', true, true); }
      sel.dispatchEvent(ev);
    }
  }

  /* 触发：点击 select 本体、包着 select 的 .pill 或 label（含图标区域）都打开自定义面板，并拦截系统原生下拉 */
  document.addEventListener('pointerdown', function (e) {
    if (!e.target || !e.target.closest) return;
    if (menu && menu.contains(e.target)) return;
    var t = e.target;
    var sel = t.closest('select');
    if (!sel) {
      var host = t.closest('.pill, label');
      if (host) {
        if (host.tagName === 'LABEL' && host.htmlFor) {
          var f = document.getElementById(host.htmlFor);
          if (f && f.tagName === 'SELECT') sel = f;
        }
        if (!sel && host.querySelector) sel = host.querySelector('select');
      }
    }
    if (sel) {
      if (sel.disabled) return;
      e.preventDefault();
      e.stopPropagation();
      if (openSel === sel) closeMenu(); else openMenu(sel);
      return;
    }
    if (openSel) closeMenu();
  }, true);

  document.addEventListener('click', function (e) {
    if (!e.target || !e.target.closest) return;
    var sel = e.target.closest('select');
    if (sel && sel.classList.contains('ms-enhanced')) {
      e.preventDefault();
      e.stopPropagation();
    }
  }, true);

  /* 菜单内部：禁止抢焦点/选中文字，点击选项或悬停移动高亮 */
  document.addEventListener('mousedown', function (e) {
    if (menu && menu.contains(e.target)) e.preventDefault();
  }, true);

  document.addEventListener('mousemove', function (e) {
    if (!menu || !e.target || !e.target.closest) return;
    var row = e.target.closest('.sms-opt');
    if (!row || !menu.contains(row)) return;
    var i = parseInt(row.getAttribute('data-i'), 10);
    if (isNaN(i) || i === actIdx) return;
    actIdx = i;
    syncAct(false);
  }, true);

  document.addEventListener('click', function (e) {
    if (!menu || !e.target || !e.target.closest) return;
    var row = e.target.closest('.sms-opt');
    if (!row || !menu.contains(row)) return;
    var i = parseInt(row.getAttribute('data-i'), 10);
    if (!isNaN(i)) choose(i);
  }, true);

  /* 键盘：Tab 到 select 后 Space/Enter/方向键打开；打开后方向键移动、Enter 选中、Esc 关闭 */
  document.addEventListener('keydown', function (e) {
    var key = e.key;
    if (!openSel) {
      var t = e.target;
      if (t && t.tagName === 'SELECT' && t.classList.contains('ms-enhanced') && !t.disabled &&
          (key === 'ArrowDown' || key === 'ArrowUp' || key === 'Enter' || key === ' ' || key === 'Spacebar')) {
        e.preventDefault();
        openMenu(t);
      }
      return;
    }
    if (key === 'ArrowDown') { e.preventDefault(); move(1); }
    else if (key === 'ArrowUp') { e.preventDefault(); move(-1); }
    else if (key === 'Home') { e.preventDefault(); actIdx = -1; move(1); }
    else if (key === 'End') { e.preventDefault(); actIdx = openSel.options.length; move(-1); }
    else if (key === 'Enter' || key === ' ' || key === 'Spacebar') { e.preventDefault(); if (actIdx >= 0) choose(actIdx); else closeMenu(); }
    else if (key === 'Escape' || key === 'Esc') { e.preventDefault(); closeMenu(); }
    else if (key === 'Tab') { closeMenu(); }
  });

  /* 页面滚动（菜单自身内部滚动除外）或窗口尺寸变化时收起 */
  window.addEventListener('scroll', function (e) {
    if (!menu) return;
    if (e.target === menu || (menu.contains && menu.contains(e.target))) return;
    closeMenu();
  }, true);
  window.addEventListener('resize', function () { if (menu) closeMenu(); });

  /* 动态插入的 select / 被移除的 select 跟随增强或收起 */
  enhanceAll(document);
  if (window.MutationObserver && document.documentElement) {
    var mo = new MutationObserver(function (muts) {
      for (var i = 0; i < muts.length; i++) {
        var m = muts[i], j;
        for (j = 0; j < m.addedNodes.length; j++) {
          var n = m.addedNodes[j];
          if (n.nodeType === 1) enhanceAll(n);
        }
        if (openSel && m.removedNodes.length) {
          for (j = 0; j < m.removedNodes.length; j++) {
            var r = m.removedNodes[j];
            if (r.nodeType === 1 && (r === openSel || (r.contains && r.contains(openSel)))) { closeMenu(); break; }
          }
          if (openSel && !document.documentElement.contains(openSel)) closeMenu();
        }
      }
    });
    mo.observe(document.documentElement, { childList: true, subtree: true });
  }
})();