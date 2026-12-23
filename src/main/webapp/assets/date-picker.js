/* ===== 自定义日期选择器：把 input[type=date] 的系统日历替换为与整体一致的磨砂玻璃月历（保留取值/change 事件） ===== */
(function () {
  'use strict';

  var dpInput = null, pop = null, viewY = 0, viewM = 0, curDate = null, selDate = null;
  var SV = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">';
  var WEEK = ['一', '二', '三', '四', '五', '六', '日'];

  function pad(n) { return n < 10 ? '0' + n : '' + n; }
  function todayD() { var n = new Date(); return new Date(n.getFullYear(), n.getMonth(), n.getDate()); }
  function parseYMD(s) {
    if (!s) return null;
    var m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(s).slice(0, 10));
    if (!m) return null;
    var d = new Date(+m[1], +m[2] - 1, +m[3]);
    if (d.getFullYear() !== +m[1] || d.getMonth() !== +m[2] - 1 || d.getDate() !== +m[3]) return null;
    return d;
  }
  function fmtYMD(d) { return d.getFullYear() + '-' + pad(d.getMonth() + 1) + '-' + pad(d.getDate()); }
  function sameDay(a, b) { return !!a && !!b && a.getFullYear() === b.getFullYear() && a.getMonth() === b.getMonth() && a.getDate() === b.getDate(); }
  function daysIn(y, m) { return new Date(y, m + 1, 0).getDate(); }
  function bounds(el) { return { min: parseYMD(el.getAttribute('min') || ''), max: parseYMD(el.getAttribute('max') || '') }; }
  function isDis(d, b) { return !!((b.min && d < b.min) || (b.max && d > b.max)); }

  function enhance(el) {
    if (!el || el.tagName !== 'INPUT' || el.type !== 'date' || el.classList.contains('ms-dp-enhanced')) return;
    el.classList.add('ms-dp-enhanced');
    el.readOnly = true;
    el.setAttribute('aria-haspopup', 'dialog');
    el.setAttribute('aria-expanded', 'false');
  }
  function enhanceAll(root) {
    var scope = root || document;
    if (scope.tagName === 'INPUT' && scope.type === 'date') enhance(scope);
    var list = scope.querySelectorAll ? scope.querySelectorAll('input[type=date]') : [];
    for (var i = 0; i < list.length; i++) enhance(list[i]);
  }

  function clearSel() { try { if (window.getSelection) window.getSelection().removeAllRanges(); } catch (e) {} }
  function dropFocus() {
    try { if (document.activeElement && document.activeElement !== document.body && document.activeElement.blur) document.activeElement.blur(); } catch (e) {}
    clearSel();
  }
  function closePicker() {
    if (dpInput) {
      dpInput.classList.remove('is-open');
      dpInput.setAttribute('aria-expanded', 'false');
      var host = dpInput.closest ? dpInput.closest('.pill') : null;
      if (host) host.classList.remove('is-open');
    }
    if (pop && pop.parentNode) pop.parentNode.removeChild(pop);
    pop = null; dpInput = null; curDate = null; selDate = null;
  }

  function render() {
    if (!pop || !dpInput) return;
    var b = bounds(dpInput);
    var today = todayD();
    var h = '<div class="sdp-head">'
      + '<button type="button" class="sdp-nav" data-nav="-1" aria-label="上个月">' + SV + '<path d="M15 6l-6 6 6 6"/></svg></button>'
      + '<div class="sdp-title">' + viewY + '年' + (viewM + 1) + '月</div>'
      + '<button type="button" class="sdp-nav" data-nav="1" aria-label="下个月">' + SV + '<path d="M9 6l6 6-6 6"/></svg></button>'
      + '</div><div class="sdp-week">';
    for (var w = 0; w < 7; w++) h += '<span>' + WEEK[w] + '</span>';
    h += '</div><div class="sdp-grid">';
    var first = new Date(viewY, viewM, 1);
    var offset = (first.getDay() + 6) % 7;
    for (var i = 0; i < 42; i++) {
      var d = new Date(viewY, viewM, 1 - offset + i);
      var cls = 'sdp-day';
      if (d.getMonth() !== viewM) cls += ' is-other';
      if (sameDay(d, today)) cls += ' is-today';
      if (sameDay(d, selDate)) cls += ' is-sel';
      if (sameDay(d, curDate)) cls += ' is-cur';
      if (isDis(d, b)) cls += ' is-dis';
      h += '<button type="button" class="' + cls + '" data-ymd="' + fmtYMD(d) + '"' + (isDis(d, b) ? ' disabled' : '') + '>' + d.getDate() + '</button>';
    }
    h += '</div><div class="sdp-foot">'
      + '<button type="button" class="sdp-btn" data-act="clear">清除</button>'
      + '<button type="button" class="sdp-btn is-primary" data-act="today">今天</button>'
      + '</div>';
    pop.innerHTML = h;
  }

  function choose(d) {
    if (!dpInput) return;
    var b = bounds(dpInput);
    if (isDis(d, b)) return;
    var el = dpInput;
    var nv = fmtYMD(d);
    var changed = el.value !== nv;
    if (changed) el.value = nv;
    closePicker();
    try { el.blur(); } catch (e) {}
    dropFocus();
    if (changed) {
      var e1, e2;
      try { e1 = new Event('input', { bubbles: true }); e2 = new Event('change', { bubbles: true }); }
      catch (e) { e1 = document.createEvent('Event'); e1.initEvent('input', true, true); e2 = document.createEvent('Event'); e2.initEvent('change', true, true); }
      el.dispatchEvent(e1);
      el.dispatchEvent(e2);
    }
  }

  function openPicker(el) {
    closePicker();
    enhance(el);
    dpInput = el;
    selDate = parseYMD(el.value);
    var base = selDate || todayD();
    viewY = base.getFullYear(); viewM = base.getMonth(); curDate = new Date(base.getFullYear(), base.getMonth(), base.getDate());
    pop = document.createElement('div');
    pop.className = 'sdp-pop';
    pop.setAttribute('role', 'dialog');
    pop.setAttribute('tabindex', '-1');
    pop.setAttribute('aria-label', el.getAttribute('aria-label') || '选择日期');
    render();
    var r = el.getBoundingClientRect();
    document.body.appendChild(pop);
    var pw = pop.offsetWidth, ph = pop.offsetHeight;
    var vw = window.innerWidth, vh = window.innerHeight;
    var left = Math.max(8, Math.min(r.left, vw - pw - 8));
    var below = vh - r.bottom - 8, above = r.top - 8;
    var up = (below < ph + 6) && (above > below);
    var top = up ? Math.max(8, r.top - ph - 6) : Math.min(r.bottom + 6, Math.max(8, vh - ph - 8));
    pop.style.left = Math.round(left) + 'px';
    pop.style.top = Math.round(top) + 'px';
    if (up) pop.classList.add('is-up');
    el.classList.add('is-open');
    el.setAttribute('aria-expanded', 'true');
    var host = el.closest ? el.closest('.pill') : null;
    if (host) host.classList.add('is-open');
    try { pop.focus({ preventScroll: true }); } catch (e) {}
    dropFocus();
  }

  function shiftMonth(delta) {
    var day = curDate ? curDate.getDate() : 1;
    var ty = viewY, tm = viewM + delta;
    var tmp = new Date(ty, tm, 1);
    viewY = tmp.getFullYear(); viewM = tmp.getMonth();
    curDate = new Date(viewY, viewM, Math.min(day, daysIn(viewY, viewM)));
    render();
  }

  function moveCur(deltaDays) {
    curDate = new Date(curDate.getFullYear(), curDate.getMonth(), curDate.getDate() + deltaDays);
    if (curDate.getFullYear() !== viewY || curDate.getMonth() !== viewM) { viewY = curDate.getFullYear(); viewM = curDate.getMonth(); }
    render();
  }

  function moveMonthCur(delta) {
    var y = curDate.getFullYear(), m = curDate.getMonth() + delta, d = curDate.getDate();
    var t = new Date(y, m, 1);
    curDate = new Date(t.getFullYear(), t.getMonth(), Math.min(d, daysIn(t.getFullYear(), t.getMonth())));
    viewY = curDate.getFullYear(); viewM = curDate.getMonth();
    render();
  }

  function findDateInput(t) {
    if (!t || !t.closest) return null;
    if (t.tagName === 'INPUT' && t.type === 'date') return t;
    if (t.tagName === 'INPUT' && t.getAttribute && t.getAttribute('type') === 'date') return t;
    var host = t.closest('.pill, label');
    if (host) {
      if (host.tagName === 'LABEL' && host.htmlFor) {
        var f = document.getElementById(host.htmlFor);
        if (f && f.tagName === 'INPUT' && f.type === 'date') return f;
      }
      if (host.querySelector) {
        var s = host.querySelector('input[type=date]');
        if (s) return s;
      }
    }
    return null;
  }

  document.addEventListener('pointerdown', function (e) {
    if (!e.target || !e.target.closest) return;
    if (pop && pop.contains(e.target)) return;
    var el = findDateInput(e.target);
    if (el) {
      e.preventDefault();
      e.stopPropagation();
      if (dpInput === el) closePicker(); else openPicker(el);
      return;
    }
    if (dpInput) closePicker();
  }, true);

  document.addEventListener('click', function (e) {
    if (!e.target || !e.target.closest) return;
    var el = e.target.closest('input[type=date]');
    if (el && el.classList.contains('ms-dp-enhanced')) { e.preventDefault(); e.stopPropagation(); }
  }, true);

  document.addEventListener('mousedown', function (e) {
    if (!e.target || !e.target.closest) return;
    if ((pop && pop.contains(e.target)) || (e.target.tagName === 'INPUT' && e.target.classList.contains('ms-dp-enhanced'))) e.preventDefault();
  }, true);

  document.addEventListener('selectstart', function (e) {
    if (!e.target || !e.target.closest) return;
    if ((e.target.tagName === 'INPUT' && e.target.classList.contains('ms-dp-enhanced')) ||
        (e.target.closest('.sdp-pop'))) e.preventDefault();
  }, true);

  document.addEventListener('dblclick', function (e) {
    if (!e.target || !e.target.closest) return;
    if (e.target.closest('input.ms-dp-enhanced, .sdp-pop')) e.preventDefault();
  }, true);

  document.addEventListener('click', function (e) {
    if (!pop || !e.target || !e.target.closest) return;
    var t = e.target.closest('button');
    if (!t || !pop.contains(t)) return;
    var nav = t.getAttribute('data-nav');
    if (nav) { shiftMonth(parseInt(nav, 10)); return; }
    var act = t.getAttribute('data-act');
    if (act === 'clear') {
      var el = dpInput;
      var had = el.value !== '';
      if (had) el.value = '';
      closePicker();
      try { el.blur(); } catch (er) {}
      dropFocus();
      if (had) {
        var e1 = document.createEvent('Event'); e1.initEvent('input', true, true); el.dispatchEvent(e1);
        var e2 = document.createEvent('Event'); e2.initEvent('change', true, true); el.dispatchEvent(e2);
      }
      return;
    }
    if (act === 'today') {
      var td = todayD(), b = bounds(dpInput);
      if (!isDis(td, b)) { choose(td); }
      else { viewY = td.getFullYear(); viewM = td.getMonth(); curDate = td; render(); }
      return;
    }
    var ymd = t.getAttribute('data-ymd');
    if (ymd) {
      var d = parseYMD(ymd);
      if (d) choose(d);
    }
  }, true);

  document.addEventListener('keydown', function (e) {
    var key = e.key;
    if (!dpInput) {
      var t = e.target;
      if (t && t.tagName === 'INPUT' && t.type === 'date' && t.classList.contains('ms-dp-enhanced') &&
          (key === 'Enter' || key === ' ' || key === 'Spacebar' || key === 'ArrowDown')) {
        e.preventDefault();
        openPicker(t);
      }
      return;
    }
    if (key === 'ArrowLeft') { e.preventDefault(); moveCur(-1); }
    else if (key === 'ArrowRight') { e.preventDefault(); moveCur(1); }
    else if (key === 'ArrowUp') { e.preventDefault(); moveCur(-7); }
    else if (key === 'ArrowDown') { e.preventDefault(); moveCur(7); }
    else if (key === 'PageUp') { e.preventDefault(); moveMonthCur(-1); }
    else if (key === 'PageDown') { e.preventDefault(); moveMonthCur(1); }
    else if (key === 'Home') { e.preventDefault(); var td = todayD(); viewY = td.getFullYear(); viewM = td.getMonth(); curDate = td; render(); }
    else if (key === 'Enter' || key === ' ' || key === 'Spacebar') { e.preventDefault(); if (curDate) choose(curDate); }
    else if (key === 'Escape' || key === 'Esc') { e.preventDefault(); closePicker(); dropFocus(); }
    else if (key === 'Tab') { closePicker(); }
  });

  window.addEventListener('scroll', function (e) {
    if (!pop) return;
    if (e.target === pop || (pop.contains && pop.contains(e.target))) return;
    closePicker();
  }, true);
  window.addEventListener('resize', function () { if (pop) closePicker(); });

  enhanceAll(document);
  if (window.MutationObserver && document.documentElement) {
    var mo = new MutationObserver(function (muts) {
      for (var i = 0; i < muts.length; i++) {
        var m = muts[i], j;
        for (j = 0; j < m.addedNodes.length; j++) {
          var n = m.addedNodes[j];
          if (n.nodeType === 1) enhanceAll(n);
        }
        if (dpInput && m.removedNodes.length) {
          for (j = 0; j < m.removedNodes.length; j++) {
            var r = m.removedNodes[j];
            if (r.nodeType === 1 && (r === dpInput || (r.contains && r.contains(dpInput)))) { closePicker(); break; }
          }
          if (dpInput && !document.documentElement.contains(dpInput)) closePicker();
        }
      }
    });
    mo.observe(document.documentElement, { childList: true, subtree: true });
  }
})();