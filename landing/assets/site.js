/* SplitUp website — shared behaviour: theme toggle, screenshot lightbox, report form. */
(function () {
  'use strict';

  /* ---------- Theme toggle (choice stored in localStorage; applied before first paint in <head>) ---------- */
  var KEY = 'splitup-theme';
  var prefersReducedNav = function () { return !!(window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches); };
  var root = document.documentElement;
  var mq = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;

  function effectiveTheme() {
    var t = root.getAttribute('data-theme');
    if (t === 'light' || t === 'dark') return t;
    return mq && mq.matches ? 'dark' : 'light';
  }

  function syncThemeButton() {
    var theme = effectiveTheme();
    var btn = document.getElementById('theme-toggle');
    if (btn) {
      var next = theme === 'dark' ? 'light' : 'dark';
      var label = btn.getAttribute('data-label-' + next) || ('Switch to ' + next + ' mode');
      btn.setAttribute('aria-label', label);
      btn.setAttribute('title', label);
    }
    var meta = document.querySelector('meta[name="theme-color"]');
    if (meta) meta.setAttribute('content', theme === 'dark' ? '#0A1222' : '#FCFBF9');
  }

  document.addEventListener('click', function (event) {
    var btn = event.target && event.target.closest ? event.target.closest('#theme-toggle') : null;
    if (!btn) return;
    var next = effectiveTheme() === 'dark' ? 'light' : 'dark';
    var applyTheme = function () { root.setAttribute('data-theme', next); };
    if (document.startViewTransition && !prefersReducedNav()) { document.startViewTransition(applyTheme); } else { applyTheme(); }
    try { localStorage.setItem(KEY, next); } catch (e) { /* storage can be blocked */ }
    syncThemeButton();
  });

  if (mq) {
    var onSchemeChange = function () {
      if (!root.getAttribute('data-theme')) syncThemeButton();
    };
    if (mq.addEventListener) mq.addEventListener('change', onSchemeChange);
    else if (mq.addListener) mq.addListener(onSchemeChange);
  }
  syncThemeButton();

  /* Close the mobile menu when a link inside it is used or focus leaves it. */
  document.addEventListener('click', function (event) {
    var link = event.target && event.target.closest ? event.target.closest('.nav-panel a') : null;
    if (!link) return;
    var details = link.closest('details');
    if (details) details.open = false;
  });

  /* ---------- Screenshot lightbox ---------- */
  var dialog = document.getElementById('lightbox');
  if (dialog && typeof dialog.showModal === 'function') {
    var lbImg = dialog.querySelector('img');
    var lbCap = dialog.querySelector('[data-lightbox-caption]');
    var lbClose = dialog.querySelector('.lightbox-close');

    document.querySelectorAll('[data-shot]').forEach(function (shot) {
      shot.addEventListener('click', function () {
        var img = shot.querySelector('img');
        lbImg.src = shot.getAttribute('data-full') || (img ? img.currentSrc || img.src : '');
        lbImg.alt = img ? img.alt : '';
        lbCap.textContent = shot.getAttribute('data-caption') || '';
        dialog.showModal();
        if (lbClose) lbClose.focus();
      });
    });

    var lbClosing = false;
    function closeAnimated() {
      if (lbClosing || !dialog.open) return;
      lbClosing = true;
      dialog.classList.add('closing');
      setTimeout(function () { dialog.classList.remove('closing'); lbClosing = false; dialog.close(); }, prefersReduced ? 0 : 180);
    }
    dialog.addEventListener('cancel', function (event) { event.preventDefault(); closeAnimated(); });
    if (lbClose) lbClose.addEventListener('click', closeAnimated);
    dialog.addEventListener('click', function (event) {
      if (event.target === dialog) closeAnimated();
    });
  }


  /* ---------- Interactive upgrades: reveals, spy, progress, to-top, FAQ, count-up, parallax ---------- */
  var prefersReduced = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;

  // Scroll reveals (graceful: everything visible if IO unsupported or reduced motion)
  document.querySelectorAll('.page-main .card:not(.reveal), .center-page:not(.reveal)').forEach(function (el) { el.classList.add('reveal'); });
  var revealTargets = document.querySelectorAll('.reveal, [data-reveal]');
  if ('IntersectionObserver' in window && !prefersReduced && revealTargets.length) {
    var revealIO = new IntersectionObserver(function (entries) {
      entries.forEach(function (en) {
        if (en.isIntersecting) { en.target.classList.add('is-visible'); revealIO.unobserve(en.target); }
      });
    }, { threshold: 0.12, rootMargin: '0px 0px -8% 0px' });
    revealTargets.forEach(function (el) { revealIO.observe(el); });
  } else {
    revealTargets.forEach(function (el) { el.classList.add('is-visible'); });
  }

  // Reading progress bar + back-to-top visibility (one scroll listener, rAF-throttled)
  var progressEl = document.querySelector('[data-scroll-progress]');
  var toTopBtn = document.querySelector('[data-to-top]');
  var ticking = false;
  function onScroll() {
    if (ticking) return; ticking = true;
    requestAnimationFrame(function () {
      ticking = false;
      var y = window.scrollY || document.documentElement.scrollTop || 0;
      var h = document.documentElement.scrollHeight - window.innerHeight;
      if (progressEl) progressEl.style.transform = 'scaleX(' + (h > 0 ? Math.min(1, Math.max(0, y / h)) : 0) + ')';
      if (toTopBtn) toTopBtn.hidden = y < 600;
    });
  }
  window.addEventListener('scroll', onScroll, { passive: true });
  onScroll();
  if (toTopBtn) toTopBtn.addEventListener('click', function () {
    window.scrollTo({ top: 0, behavior: prefersReduced ? 'auto' : 'smooth' });
  });

  // Active nav link highlighting
  var spyLinks = document.querySelectorAll('[data-spy]');
  var spyIds = [];
  spyLinks.forEach(function (a) { spyIds.push(a.getAttribute('data-spy')); });
  if ('IntersectionObserver' in window && spyIds.length) {
    var spyIO = new IntersectionObserver(function (entries) {
      entries.forEach(function (en) {
        if (en.isIntersecting) {
          spyLinks.forEach(function (a) {
            if (a.getAttribute('data-spy') === en.target.id) a.setAttribute('aria-current', 'true');
            else a.removeAttribute('aria-current');
          });
        }
      });
    }, { rootMargin: '-45% 0px -50% 0px' });
    spyIds.forEach(function (id) { var t = document.getElementById(id); if (t) spyIO.observe(t); });
  }

  // FAQ: one open at a time
  document.querySelectorAll('.faq-item').forEach(function (item) {
    item.addEventListener('toggle', function () {
      if (item.open) document.querySelectorAll('.faq-item[open]').forEach(function (o) { if (o !== item) o.open = false; });
    });
  });

  // Count-up for the bill total
  document.querySelectorAll('[data-countup]').forEach(function (el) {
    if (prefersReduced || !('IntersectionObserver' in window)) return;
    var target = parseFloat(el.getAttribute('data-count-target') || '0');
    var prefix = el.getAttribute('data-count-prefix') || '';
    var decimals = parseInt(el.getAttribute('data-count-decimals') || '0', 10);
    var done = false;
    var io = new IntersectionObserver(function (entries) {
      entries.forEach(function (en) {
        if (!en.isIntersecting || done) return; done = true; io.disconnect();
        var start = null, dur = 900;
        function step(ts) {
          if (!start) start = ts;
          var p = Math.min(1, (ts - start) / dur);
          var eased = 1 - Math.pow(1 - p, 3);
          el.textContent = prefix + (target * eased).toFixed(decimals);
          if (p < 1) requestAnimationFrame(step);
        }
        requestAnimationFrame(step);
      });
    }, { threshold: 0.4 });
    io.observe(el);
  });

  // Hero phone gentle parallax (pointer fine devices only, reduced-motion safe)
  var heroVisual = document.querySelector('.hero-visual');
  if (heroVisual && !prefersReduced && window.matchMedia && window.matchMedia('(pointer: fine)').matches) {
    var hero = document.querySelector('.hero');
    if (hero) hero.addEventListener('pointermove', function (e) {
      var r = hero.getBoundingClientRect();
      var x = (e.clientX - r.left) / Math.max(1, r.width) - 0.5;
      var y = (e.clientY - r.top) / Math.max(1, r.height) - 0.5;
      heroVisual.style.transform = 'translate(' + (x * 8) + 'px,' + (y * 6) + 'px)';
    });
  }

  // Lightbox arrows + keyboard + counter (enhances the existing dialog wiring)
  var lbDialog = document.getElementById('lightbox');
  if (lbDialog) {
    var shots = Array.prototype.slice.call(document.querySelectorAll('[data-shot]'));
    var lbCount = lbDialog.querySelector('[data-lightbox-count]');
    var lbCapEl = lbDialog.querySelector('[data-lightbox-caption]');
    var lbImgEl = lbDialog.querySelector('img');
    var currentShot = -1;
    function showShot(i, dir) {
      if (!shots.length) return;
      currentShot = ((i % shots.length) + shots.length) % shots.length;
      if (dir) {
        lbDialog.classList.remove('is-nav-next', 'is-nav-prev');
        void lbDialog.offsetWidth;
        lbDialog.classList.add(dir > 0 ? 'is-nav-next' : 'is-nav-prev');
      }
      var shot = shots[currentShot];
      var img = shot.querySelector('img');
      lbImgEl.src = shot.getAttribute('data-full') || (img ? img.currentSrc || img.src : '');
      lbImgEl.alt = img ? img.alt : '';
      if (lbCapEl) lbCapEl.textContent = shot.getAttribute('data-caption') || '';
      if (lbCount) lbCount.textContent = (currentShot + 1) + ' / ' + shots.length;
    }
    shots.forEach(function (shot, i) {
      shot.addEventListener('click', function () { currentShot = i; if (lbCount) lbCount.textContent = (i + 1) + ' / ' + shots.length; });
    });
    var prevBtn = lbDialog.querySelector('[data-lightbox-prev]');
    var nextBtn = lbDialog.querySelector('[data-lightbox-next]');
    if (prevBtn) prevBtn.addEventListener('click', function () { showShot(currentShot - 1, -1); });
    if (nextBtn) nextBtn.addEventListener('click', function () { showShot(currentShot + 1, 1); });
    lbDialog.addEventListener('keydown', function (e) {
      if (e.key === 'ArrowLeft') { e.preventDefault(); showShot(currentShot - 1); }
      if (e.key === 'ArrowRight') { e.preventDefault(); showShot(currentShot + 1); }
    });
  }

  /* ---------- Live split calculator ---------- */
  var calcForm = document.querySelector('[data-calc]');
  if (calcForm) {
    var outEl = calcForm.closest('.calc-grid') ? calcForm.closest('.calc-grid').querySelector('[data-calc-out]') : null;
    var grid = calcForm.closest('.calc-grid');
    outEl = grid ? grid.querySelector('[data-calc-out]') : null;
    var summaryEl = grid ? grid.querySelector('[data-calc-summary]') : null;
    var copyBtn = grid ? grid.querySelector('[data-calc-copy]') : null;
    var copiedEl = grid ? grid.querySelector('[data-calc-copied]') : null;
    var peopleEl = grid ? grid.querySelector('[data-calc-people]') : null;
    var payerSel = grid ? grid.querySelector('[data-calc-payer]') : null;
    var amountInput = grid ? grid.querySelector('[data-calc-amount]') : null;
    var descInput = grid ? grid.querySelector('[data-calc-desc]') : null;
    var currencySel = grid ? grid.querySelector('[data-calc-currency]') : null;
    var addBtn = grid ? grid.querySelector('[data-calc-add]') : null;
    var modeBtns = grid ? grid.querySelectorAll('[data-calc-mode]') : [];
    var barsEl = grid ? grid.querySelector('[data-calc-bars]') : null;
    var presetBtns = grid ? grid.querySelectorAll('[data-preset]') : [];
    var resetBtn = grid ? grid.querySelector('[data-calc-reset]') : null;
    var mode = 'equal';
    var personSeq = 0;
    var lastLines = [];

    function fmt(n) {
      var sym = currencySel && currencySel.selectedOptions && currencySel.selectedOptions[0] ? currencySel.selectedOptions[0].getAttribute('data-symbol') : '€';
      return sym + n.toFixed(2);
    }
    function personName(row) {
      var inp = row.querySelector('[data-calc-name]');
      var v = inp ? inp.value.trim() : '';
      return v || ('Person ' + (row.getAttribute('data-seq') || ''));
    }
    function addPersonRow(name) {
      personSeq += 1;
      var row = document.createElement('div');
      row.className = 'calc-person';
      row.setAttribute('data-seq', String(personSeq));
      var nameInp = document.createElement('input');
      nameInp.type = 'text'; nameInp.setAttribute('data-calc-name', '');
      nameInp.placeholder = 'Name'; nameInp.autocomplete = 'off'; nameInp.value = name || '';
      var shareInp = document.createElement('input');
      shareInp.type = 'number'; shareInp.setAttribute('data-calc-share', '');
      shareInp.className = 'calc-share'; shareInp.min = '0'; shareInp.step = '0.01';
      shareInp.setAttribute('inputmode', 'decimal'); shareInp.placeholder = 'Amount';
      if (mode !== 'custom') shareInp.hidden = true;
      var rem = document.createElement('button');
      rem.type = 'button'; rem.className = 'calc-remove'; rem.textContent = 'Remove';
      rem.setAttribute('aria-label', 'Remove person');
      row.appendChild(nameInp); row.appendChild(shareInp); row.appendChild(rem);
      peopleEl.appendChild(row);
      rem.addEventListener('click', function () { row.classList.add('is-removing'); setTimeout(function () { row.remove(); refreshPayer(); render(); }, prefersReduced ? 0 : 180); });
      nameInp.addEventListener('input', function () { refreshPayer(); render(); });
      shareInp.addEventListener('input', render);
      return row;
    }
    function refreshPayer() {
      if (!payerSel) return;
      var prev = payerSel.value;
      payerSel.innerHTML = '';
      peopleEl.querySelectorAll('.calc-person').forEach(function (row) {
        var opt = document.createElement('option');
        opt.value = row.getAttribute('data-seq');
        opt.textContent = personName(row);
        payerSel.appendChild(opt);
      });
      if (prev && payerSel.querySelector('option[value="' + prev + '"]')) payerSel.value = prev;
    }
    function setMode(m) {
      mode = m;
      modeBtns.forEach(function (b) {
        var on = b.getAttribute('data-calc-mode') === m;
        b.classList.toggle('is-active', on);
        b.setAttribute('aria-pressed', on ? 'true' : 'false');
      });
      peopleEl.querySelectorAll('[data-calc-share]').forEach(function (inp) { inp.hidden = m !== 'custom'; });
      render();
    }
    modeBtns.forEach(function (b) { b.addEventListener('click', function () { setMode(b.getAttribute('data-calc-mode')); }); });
    if (addBtn) addBtn.addEventListener('click', function () { addPersonRow(''); render(); });
    [amountInput, descInput].forEach(function (el) { if (el) el.addEventListener('input', render); });
    if (payerSel) payerSel.addEventListener('change', render);
    if (currencySel) currencySel.addEventListener('change', render);
    calcForm.addEventListener('submit', function (e) { e.preventDefault(); });

    // Seed: You (payer) + two friends, €90 dinner split 3 ways (matches the bill card above)
    var calcRestored = false;
    try {
      var savedCalc = JSON.parse(localStorage.getItem('splitup-calc-v1') || 'null');
      if (savedCalc && savedCalc.people && savedCalc.people.length) {
        if (descInput) descInput.value = savedCalc.desc || '';
        if (amountInput) amountInput.value = savedCalc.amount || '';
        if (currencySel && savedCalc.currency) currencySel.value = savedCalc.currency;
        savedCalc.people.forEach(function (p) { var r = addPersonRow(p.name || ''); var s = r.querySelector('[data-calc-share]'); if (s) s.value = p.share || ''; });
        if (savedCalc.mode) { mode = savedCalc.mode; modeBtns.forEach(function (b) { var on = b.getAttribute('data-calc-mode') === mode; b.classList.toggle('is-active', on); b.setAttribute('aria-pressed', on ? 'true' : 'false'); }); peopleEl.querySelectorAll('[data-calc-share]').forEach(function (inp) { inp.hidden = mode !== 'custom'; }); }
        calcRestored = true;
      }
    } catch (e) { /* storage blocked */ }
    if (!calcRestored) { addPersonRow('You'); addPersonRow('Anita'); addPersonRow('Rahul'); }
    refreshPayer();
    if (!calcRestored) presetBtns.forEach(function (b) { b.classList.toggle('is-active', b.getAttribute('data-preset') === 'dinner'); });
    if (calcRestored && payerSel && savedCalc && typeof savedCalc.payerIndex === 'number' && payerSel.options[savedCalc.payerIndex]) payerSel.selectedIndex = savedCalc.payerIndex;

    function esc(s) { return String(s).replace(/[&<>"']/g, function (c) { return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]; }); }

    function compute() {
      var total = parseFloat(amountInput && amountInput.value);
      if (!(total > 0)) return null;
      var rows = Array.prototype.slice.call(peopleEl.querySelectorAll('.calc-person'));
      if (rows.length < 2) return null;
      var payerSeq = payerSel ? payerSel.value : (rows[0] ? rows[0].getAttribute('data-seq') : '');
      var shares = [];
      var i, amt;
      if (mode === 'custom') {
        var sum = 0;
        rows.forEach(function (row) {
          var v = parseFloat(row.querySelector('[data-calc-share]').value);
          amt = isNaN(v) ? 0 : v; sum += amt; shares.push(amt);
        });
        if (Math.abs(sum - total) > 0.005) return { error: 'Custom amounts must add up to ' + fmt(total) + ' (currently ' + fmt(sum) + ').' };
      } else {
        amt = total / rows.length;
        rows.forEach(function () { shares.push(amt); });
      }
      var payerIdx = -1;
      rows.forEach(function (row, idx) { if (row.getAttribute('data-seq') === payerSeq) payerIdx = idx; });
      if (payerIdx < 0) payerIdx = 0;
      var lines = [];
      rows.forEach(function (row, idx) {
        if (idx === payerIdx) return;
        if (shares[idx] <= 0.004) return;
        lines.push({ from: personName(row), to: personName(rows[payerIdx]), amount: shares[idx] });
      });
      return { total: total, shares: shares, rows: rows, lines: lines, payerIdx: payerIdx };
    }

    function renderBars(r) {
      if (!barsEl) return;
      if (!r || r.error || !r.shares || !r.total) { barsEl.innerHTML = ''; return; }
      var html = '';
      r.shares.forEach(function (s) {
        var pct = r.total > 0 ? Math.max(0, (s / r.total) * 100) : 0;
        html += '<span class="calc-bar" style="width:' + pct.toFixed(2) + '%"></span>';
      });
      barsEl.innerHTML = html;
    }
    function clearPresetActive() {
      presetBtns.forEach(function (b) { b.classList.remove('is-active'); });
    }
    function applyPreset(name) {
      var presets = {
        dinner: { desc: 'Dinner', total: 90, people: ['You', 'Anita', 'Rahul'] },
        trip: { desc: 'Weekend trip', total: 240, people: ['You', 'Anita', 'Rahul', 'Priya'] },
        rent: { desc: 'Rent', total: 850, people: ['You', 'Alex'] }
      };
      var p = presets[name];
      if (!p) return;
      if (descInput) descInput.value = p.desc;
      if (amountInput) amountInput.value = String(p.total);
      peopleEl.innerHTML = '';
      p.people.forEach(function (n) { addPersonRow(n); });
      refreshPayer();
      if (payerSel && payerSel.options.length) payerSel.selectedIndex = 0;
      presetBtns.forEach(function (b) { b.classList.toggle('is-active', b.getAttribute('data-preset') === name); });
      render();
    }
    presetBtns.forEach(function (b) {
      b.addEventListener('click', function () { applyPreset(b.getAttribute('data-preset')); });
    });
    [amountInput, descInput].forEach(function (el) { if (el) el.addEventListener('input', clearPresetActive); });
    if (payerSel) payerSel.addEventListener('change', clearPresetActive);
    if (currencySel) currencySel.addEventListener('change', clearPresetActive);
    modeBtns.forEach(function (b) { b.addEventListener('click', clearPresetActive); });
    if (addBtn) addBtn.addEventListener('click', clearPresetActive);

    function saveCalcState() {
      try {
        var people = [];
        peopleEl.querySelectorAll('.calc-person').forEach(function (row) { people.push({ name: row.querySelector('[data-calc-name]').value, share: row.querySelector('[data-calc-share]').value }); });
        localStorage.setItem('splitup-calc-v1', JSON.stringify({ desc: descInput ? descInput.value : '', amount: amountInput ? amountInput.value : '', currency: currencySel ? currencySel.value : '', mode: mode, payerIndex: payerSel ? payerSel.selectedIndex : 0, people: people }));
      } catch (e) { /* storage blocked */ }
    }
    if (resetBtn) resetBtn.addEventListener('click', function () { try { localStorage.removeItem('splitup-calc-v1'); } catch (e) {} applyPreset('dinner'); });

    function render() {
      if (copiedEl) copiedEl.hidden = true;
      var r = compute();
      if (!r) {
        if (summaryEl) summaryEl.textContent = '';
        if (outEl) outEl.innerHTML = '<p class="calc-empty">Add a total and at least one other person to see the split.</p>';
        if (copyBtn) copyBtn.disabled = true;
        lastLines = [];
        renderBars(null); saveCalcState();
        return;
      }
      if (r.error) {
        if (summaryEl) summaryEl.textContent = '';
        if (outEl) outEl.innerHTML = '<p class="calc-empty">' + esc(r.error) + '</p>';
        if (copyBtn) copyBtn.disabled = true;
        lastLines = [];
        renderBars(null); saveCalcState();
        return;
      }
      var desc = descInput && descInput.value.trim() ? descInput.value.trim() : 'SplitUp bill';
      var payerName = personName(r.rows[r.payerIdx]);
      if (summaryEl) summaryEl.textContent = desc + ' — ' + fmt(r.total) + ', paid by ' + payerName;
      var html = '';
      r.lines.forEach(function (ln) {
        html += '<div class="calc-line"><span><strong>' + esc(ln.from) + '</strong> owes <strong>' + esc(ln.to) + '</strong></span><span class="calc-amt">' + fmt(ln.amount) + '</span></div>';
      });
      if (!r.lines.length) html = '<p class="calc-empty">Settled — nobody owes anything.</p>';
      if (outEl) outEl.innerHTML = html;
      lastLines = r.lines.map(function (ln) { return ln.from + ' owes ' + ln.to + ': ' + fmt(ln.amount); });
      if (summaryEl && lastLines.length) summaryEl.textContent += ' · ' + lastLines.join(' · ');
      if (copyBtn) copyBtn.disabled = !lastLines.length;
      renderBars(r); saveCalcState();
    }

    if (copyBtn) copyBtn.addEventListener('click', function () {
      var text = (summaryEl ? summaryEl.textContent : '') + '\n' + lastLines.join('\n');
      function done() { if (copiedEl) copiedEl.hidden = false; }
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(done, function () { done(); });
      } else { done(); }
    });

    render();
  }


  /* ---------- Animation sweep: spotlight, FAQ filter, copy-hash, swipe, header shadow ---------- */
  var finePointer = window.matchMedia && window.matchMedia('(pointer: fine)').matches;
  if (finePointer && !prefersReduced) {
    document.querySelectorAll('.feature, .install-card, .whatsnew-card, .calc-card, .calc-results').forEach(function (el) {
      el.classList.add('spotlight');
      el.addEventListener('pointermove', function (e) {
        var r = el.getBoundingClientRect();
        el.style.setProperty('--mx', ((e.clientX - r.left) / Math.max(1, r.width) * 100) + '%');
        el.style.setProperty('--my', ((e.clientY - r.top) / Math.max(1, r.height) * 100) + '%');
      });
    });
  }

  // Header shadow on scroll (throttled via existing rAF pattern)
  var headerEl = document.querySelector('.site-header');
  if (headerEl) {
    var headerTick = false;
    window.addEventListener('scroll', function () {
      if (headerTick) return; headerTick = true;
      requestAnimationFrame(function () {
        headerTick = false;
        headerEl.classList.toggle('is-scrolled', (window.scrollY || 0) > 8);
      });
    }, { passive: true });
  }

  // FAQ live filter
  var faqFilter = document.querySelector('[data-faq-filter]');
  var faqNoMatch = document.querySelector('[data-faq-nomatch]');
  if (faqFilter) {
    var faqItems = Array.prototype.slice.call(document.querySelectorAll('.faq-item'));
    faqFilter.addEventListener('input', function () {
      var q = faqFilter.value.trim().toLowerCase();
      var visible = 0;
      faqItems.forEach(function (item) {
        var hit = !q || item.textContent.toLowerCase().indexOf(q) !== -1;
        item.classList.toggle('is-hidden', !hit);
        if (hit) visible++;
      });
      if (faqNoMatch) faqNoMatch.hidden = visible !== 0 || !q;
    });
  }

  // Copyable verification hashes
  document.querySelectorAll('[data-copy-hash-btn]').forEach(function (btn) {
    btn.addEventListener('click', function () {
      var wrap = btn.closest('p');
      var code = wrap ? wrap.querySelector('[data-copy-hash]') : null;
      var text = code ? code.textContent.trim() : '';
      if (!text) return;
      function done() {
        var old = btn.textContent;
        btn.textContent = 'Copied';
        btn.classList.add('is-copied');
        setTimeout(function () { btn.textContent = old; btn.classList.remove('is-copied'); }, 1600);
      }
      if (navigator.clipboard && navigator.clipboard.writeText) {
        navigator.clipboard.writeText(text).then(done, function () { done(); });
      } else { done(); }
    });
  });

  // Lightbox swipe (touch) navigation
  var swipeDialog = document.getElementById('lightbox');
  if (swipeDialog) {
    var touchX = null;
    swipeDialog.addEventListener('touchstart', function (e) {
      touchX = e.changedTouches && e.changedTouches[0] ? e.changedTouches[0].clientX : null;
    }, { passive: true });
    swipeDialog.addEventListener('touchend', function (e) {
      if (touchX === null) return;
      var endX = e.changedTouches && e.changedTouches[0] ? e.changedTouches[0].clientX : touchX;
      var dx = endX - touchX;
      touchX = null;
      if (Math.abs(dx) < 42) return;
      var evt = new KeyboardEvent('keydown', { key: dx < 0 ? 'ArrowRight' : 'ArrowLeft', bubbles: true });
      swipeDialog.dispatchEvent(evt);
    }, { passive: true });
  }



  /* ---------- Report log character counter ---------- */
  var logCountEl = document.querySelector('[data-log-count]');
  var logArea = document.getElementById('log');
  if (logCountEl && logArea) {
    var updateLogCount = function () {
      var n = logArea.value.length;
      logCountEl.textContent = n + (n === 1 ? ' character' : ' characters');
      logCountEl.classList.toggle('is-long', n > 5000);
    };
    logArea.addEventListener('input', updateLogCount);
    updateLogCount();
  }


  /* ---------- Changelog search filter ---------- */
  var clFilter = document.querySelector('[data-changelog-filter]');
  var clNoMatch = document.querySelector('[data-changelog-nomatch]');
  if (clFilter) {
    var clEntries = Array.prototype.slice.call(document.querySelectorAll('.changelog-entry'));
    clFilter.addEventListener('input', function () {
      var q = clFilter.value.trim().toLowerCase(); var vis = 0;
      clEntries.forEach(function (el) { var hit = !q || el.textContent.toLowerCase().indexOf(q) !== -1; el.classList.toggle('is-hidden', !hit); if (hit) { vis++; el.classList.add('is-visible'); } });
      if (clNoMatch) clNoMatch.hidden = vis !== 0 || !q;
    });
  }


  /* ---------- Pass 4: textarea auto-grow, Escape closes menu ---------- */
  document.querySelectorAll('#report-form textarea:not(.log)').forEach(function (ta) {
    var grow = function () { ta.style.height = 'auto'; ta.style.height = Math.min(320, ta.scrollHeight) + 'px'; };
    ta.addEventListener('input', grow);
    grow();
  });
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape') document.querySelectorAll('details.nav-menu[open]').forEach(function (d) { d.open = false; });
  });

  /* ---------- Report form ---------- */
  var form = document.getElementById('report-form');
  if (!form) return;

  function field(id) { return document.getElementById(id); }
  function value(id) {
    var el = field(id);
    return el ? el.value.trim() : '';
  }
  function setError(id, message) {
    var el = field(id);
    var msg = field(id + '-error');
    if (el) el.setAttribute('aria-invalid', message ? 'true' : 'false');
    if (msg) {
      msg.textContent = message || '';
      msg.hidden = !message;
    }
  }
  function clearOnInput(id) {
    var el = field(id);
    if (!el) return;
    el.addEventListener('input', function () {
      if (el.value.trim()) setError(id, '');
    });
  }
  ['what', 'version', 'device'].forEach(clearOnInput);

  function validate() {
    var errors = [];
    if (!value('what')) {
      setError('what', 'Write one line about what happened.');
      errors.push('what');
    } else setError('what', '');
    if (!value('version')) {
      setError('version', 'Enter the app version from the bottom of Settings.');
      errors.push('version');
    } else setError('version', '');
    if (!value('device')) {
      setError('device', 'Enter the phone model and Android version.');
      errors.push('device');
    } else setError('device', '');
    return errors;
  }

  function buildBody() {
    return [
      '## What happened', value('what') || '(not filled in)', '',
      '## What I expected', value('expected') || '(not filled in)', '',
      '## Steps to reproduce', value('steps') || '(not filled in)', '',
      '## App version', value('version') || '(not filled in)', '',
      '## Device', value('device') || '(not filled in)', '',
      '## Log (optional)', '```', value('log') || '(no log)', '```'
    ].join('\n');
  }

  function buildTitle() {
    var first = value('what').split('\n')[0].trim();
    if (!first) return 'Bug: report from the SplitUp app';
    return 'Bug: ' + (first.length > 80 ? first.slice(0, 77) + '...' : first);
  }

  function buildShortBody() {
    return [
      '## What happened', value('what') || '(not filled in)', '',
      '## What I expected', value('expected') || '(not filled in)', '',
      '## Steps to reproduce', value('steps') || '(not filled in)', '',
      '## App version', value('version') || '(not filled in)', '',
      '## Device', value('device') || '(not filled in)', '',
      '## Log (optional)', '```',
      '(The log was too long for this link. Use "Copy the report" on the report page and paste the full report here.)',
      '```'
    ].join('\n');
  }

  var MAX_URL = 7000;

  function issueUrl(body) {
    return 'https://github.com/sreejith19931/SplitUp/issues/new'
      + '?title=' + encodeURIComponent(buildTitle())
      + '&body=' + encodeURIComponent(body || buildBody());
  }

  function showStatus(text) {
    var status = field('copied');
    if (status) status.textContent = text;
  }

  function copyText(text, done, failed) {
    function fallback() {
      var area = document.createElement('textarea');
      area.value = text;
      document.body.appendChild(area);
      area.select();
      try {
        document.execCommand('copy');
        if (done) done();
      } catch (e) {
        if (failed) failed();
      }
      document.body.removeChild(area);
    }
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(text).then(function () { if (done) done(); }, fallback);
    } else {
      fallback();
    }
  }

  function reportErrors() {
    var errors = validate();
    if (errors.length) {
      var first = field(errors[0]);
      if (first) first.focus();
      showStatus(errors.length === 1 ? 'Fix the field marked in red first.' : 'Fix the fields marked in red first.');
      return true;
    }
    return false;
  }

  form.addEventListener('submit', function (event) {
    event.preventDefault();
    if (reportErrors()) return;
    showStatus('');
    var fullBody = buildBody();
    var url = issueUrl(fullBody);
    if (url.length > MAX_URL) {
      // A long log can exceed what GitHub accepts in a query string. Copy the
      // full report and open the issue with the fields plus a placeholder.
      copyText(buildTitle() + '\n\n' + fullBody,
        function () { showStatus('The log was too long for the link, so the full report was copied. Paste it into the issue body.'); },
        function () { showStatus('The log was too long for the link. Use Copy the report and paste it into the issue body.'); });
      url = issueUrl(buildShortBody());
    }
    window.open(url, '_blank', 'noopener');
  });

  var copyBtn = field('copy');
  if (copyBtn) {
    copyBtn.addEventListener('click', function () {
      if (reportErrors()) return;
      showStatus('');
      var text = buildTitle() + '\n\n' + buildBody();
      copyText(text,
        function () { showStatus('Copied. Paste it in a GitHub issue or an email.'); },
        function () { showStatus('Copy failed. Select the text and copy it by hand.'); });
    });
  }

  var emailBtn = field('email');
  if (emailBtn) {
    emailBtn.addEventListener('click', function () {
      if (reportErrors()) return;
      showStatus('');
      var subject = buildTitle();
      var fullBody = buildBody() + '\n\n(Tip: in SplitUp open Settings → Report a bug and tap Share to attach the log file to your email.)';
      var mailUrl = 'mailto:sreejith19931@gmail.com'
        + '?subject=' + encodeURIComponent(subject)
        + '&body=' + encodeURIComponent(fullBody);
      if (mailUrl.length > MAX_URL) {
        copyText(buildTitle() + '\n\n' + fullBody,
          function () { showStatus('The log was too long for the email link, so the full report was copied. Paste it into the email.'); },
          function () { showStatus('The log was too long for the email link. Use Copy the report and paste it into the email.'); });
        mailUrl = 'mailto:sreejith19931@gmail.com'
          + '?subject=' + encodeURIComponent(subject)
          + '&body=' + encodeURIComponent(buildShortBody());
      }
      window.location.href = mailUrl;
    });
  }
})();
