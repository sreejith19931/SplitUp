/* SplitUp website — shared behaviour: theme toggle, screenshot lightbox, report form. */
(function () {
  'use strict';

  /* ---------- Theme toggle (choice stored in localStorage; applied before first paint in <head>) ---------- */
  var KEY = 'splitup-theme';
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
    root.setAttribute('data-theme', next);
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

    if (lbClose) lbClose.addEventListener('click', function () { dialog.close(); });
    dialog.addEventListener('click', function (event) {
      if (event.target === dialog) dialog.close();
    });
  }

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
