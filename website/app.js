// Lektvo 官网交互脚本（零外部依赖）

(() => {
  const READER_THEMES = {
    PAPER:     { label: '羊皮纸', bg: '#F7F2E7', text: '#2B2620', surface: '#FFFDF8', accent: '#30594B', divider: 'rgba(43, 38, 32, 0.12)' },
    WHITE:     { label: '纯白',   bg: '#FFFFFF', text: '#1A1A1A', surface: '#F4F4F2', accent: '#3E6656', divider: 'rgba(26, 26, 26, 0.10)' },
    GREEN:     { label: '护眼',   bg: '#CCE8CF', text: '#22301F', surface: '#C1DFC5', accent: '#3F7A4B', divider: 'rgba(34, 48, 31, 0.12)' },
    WARM_GRAY: { label: '暖灰',   bg: '#E7E3DC', text: '#2A2A28', surface: '#DED9D0', accent: '#74695A', divider: 'rgba(42, 42, 40, 0.12)' },
    NIGHT:     { label: '松墨',   bg: '#141715', text: '#D8DFD8', surface: '#222A24', accent: '#8FBFA6', divider: 'rgba(185, 189, 182, 0.14)' },
    BLACK:     { label: '纯黑',   bg: '#000000', text: '#B9BDB6', surface: '#161A16', accent: '#8FBFA6', divider: 'rgba(185, 189, 182, 0.14)' },
  };

  // 取自 domain/reader/ReaderSettings.kt LayoutPreset
  const PRESETS = {
    COMPACT: { size: 17, leading: 1.4, gap: 6, margin: 18 },
    COMFORT: { size: 19, leading: 1.6, gap: 8, margin: 24 },
    RELAXED: { size: 21, leading: 1.8, gap: 12, margin: 28 },
  };

  // ---- 宣纸日景 / 松墨夜景 切换 ----
  const root = document.documentElement;
  const themeToggle = document.getElementById('theme-toggle');
  const themeLabel = document.getElementById('theme-label');
  const sunIcon = document.getElementById('icon-sun');
  const moonIcon = document.getElementById('icon-moon');

  function applySiteTheme(theme) {
    const isDark = theme === 'dark';
    root.setAttribute('data-theme', isDark ? 'dark' : 'light');
    if (themeLabel) themeLabel.textContent = isDark ? '宣纸日景' : '松墨夜景';
    if (sunIcon && moonIcon) {
      sunIcon.style.display = isDark ? 'block' : 'none';
      moonIcon.style.display = isDark ? 'none' : 'block';
    }
    try { localStorage.setItem('lektvo-site-theme', theme); } catch (_) {}
  }

  let savedTheme = null;
  try { savedTheme = localStorage.getItem('lektvo-site-theme'); } catch (_) {}
  applySiteTheme(savedTheme === 'dark' ? 'dark' : 'light');

  if (themeToggle) {
    themeToggle.addEventListener('click', () => {
      const next = root.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
      applySiteTheme(next);
    });
  }

  // ---- 纸感排版工坊 ----
  const screen = document.getElementById('reader-screen');
  const readerBody = document.getElementById('reader-body');
  const readerModeTag = document.getElementById('reader-mode-tag');
  const sizeInput = document.getElementById('ctrl-size');
  const leadingInput = document.getElementById('ctrl-leading');
  const indentInput = document.getElementById('ctrl-indent');
  const sizeVal = document.getElementById('val-size');
  const leadingVal = document.getElementById('val-leading');
  const indentVal = document.getElementById('val-indent');

  const state = {
    theme: 'PAPER',
    font: 'SONG',
    flip: '覆盖',
    size: 19,
    leading: 1.6,
    gap: 8,
    margin: 24,
    indent: 2,
  };

  function renderReader() {
    if (!screen || !readerBody) return;
    const t = READER_THEMES[state.theme];
    screen.style.backgroundColor = t.bg;
    screen.style.color = t.text;
    screen.style.setProperty('--reader-surface', t.surface);
    screen.style.setProperty('--reader-accent', t.accent);
    screen.style.setProperty('--reader-divider', t.divider);

    readerBody.style.fontFamily = state.font === 'SONG'
      ? 'var(--font-serif)'
      : 'var(--font-sans)';
    readerBody.style.fontSize = `${state.size}px`;
    readerBody.style.lineHeight = String(state.leading);
    readerBody.style.paddingLeft = `${state.margin}px`;
    readerBody.style.paddingRight = `${state.margin}px`;
    readerBody.style.setProperty('--reader-gap', `${state.gap}px`);
    readerBody.style.setProperty('--reader-indent', `${state.indent}em`);

    if (readerModeTag) readerModeTag.textContent = `${t.label} · ${state.flip}`;
    if (sizeVal) sizeVal.textContent = `${state.size} sp`;
    if (leadingVal) leadingVal.textContent = `${state.leading.toFixed(1)}×`;
    if (indentVal) indentVal.textContent = state.indent === 0 ? '无' : `${state.indent} 字`;

    if (sizeInput) sizeInput.value = String(state.size);
    if (leadingInput) leadingInput.value = String(state.leading);
    if (indentInput) indentInput.value = String(state.indent);

    document.querySelectorAll('[data-reader-theme]').forEach((btn) => {
      btn.setAttribute('aria-pressed', String(btn.dataset.readerTheme === state.theme));
    });
    document.querySelectorAll('[data-reader-font]').forEach((btn) => {
      btn.setAttribute('aria-pressed', String(btn.dataset.readerFont === state.font));
    });
    document.querySelectorAll('[data-reader-flip]').forEach((btn) => {
      btn.setAttribute('aria-pressed', String(btn.dataset.readerFlip === state.flip));
    });
    document.querySelectorAll('[data-reader-preset]').forEach((btn) => {
      const p = PRESETS[btn.dataset.readerPreset];
      const active = p && p.size === state.size && Math.abs(p.leading - state.leading) < 0.01 && p.margin === state.margin;
      btn.setAttribute('aria-pressed', String(Boolean(active)));
    });
  }

  document.querySelectorAll('[data-reader-theme]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.theme = btn.dataset.readerTheme;
      renderReader();
    });
  });

  document.querySelectorAll('[data-reader-preset]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const p = PRESETS[btn.dataset.readerPreset];
      if (!p) return;
      state.size = p.size;
      state.leading = p.leading;
      state.gap = p.gap;
      state.margin = p.margin;
      renderReader();
    });
  });

  document.querySelectorAll('[data-reader-font]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.font = btn.dataset.readerFont;
      renderReader();
    });
  });

  document.querySelectorAll('[data-reader-flip]').forEach((btn) => {
    btn.addEventListener('click', () => {
      state.flip = btn.dataset.readerFlip;
      renderReader();
    });
  });

  if (sizeInput) {
    sizeInput.addEventListener('input', () => {
      state.size = Number(sizeInput.value);
      renderReader();
    });
  }
  if (leadingInput) {
    leadingInput.addEventListener('input', () => {
      state.leading = Number(leadingInput.value);
      renderReader();
    });
  }
  if (indentInput) {
    indentInput.addEventListener('input', () => {
      state.indent = Number(indentInput.value);
      renderReader();
    });
  }

  renderReader();

  // 点击正文线索 → 展示「重逢」提示
  const clueTrigger = document.getElementById('clue-trigger');
  const reunionToast = document.getElementById('reunion-toast');
  const closeToast = document.getElementById('close-reunion');

  if (clueTrigger && reunionToast) {
    clueTrigger.addEventListener('click', () => {
      reunionToast.classList.add('show');
    });
    clueTrigger.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        reunionToast.classList.add('show');
      }
    });
  }
  if (closeToast && reunionToast) {
    closeToast.addEventListener('click', () => {
      reunionToast.classList.remove('show');
    });
  }

  // ---- 阅读记忆 Tab 切换 ----
  const tabButtons = document.querySelectorAll('[data-memory-tab]');
  const tabPanes = document.querySelectorAll('[data-memory-pane]');
  tabButtons.forEach((btn) => {
    btn.addEventListener('click', () => {
      const target = btn.dataset.memoryTab;
      tabButtons.forEach((b) => b.setAttribute('aria-selected', String(b === btn)));
      tabPanes.forEach((pane) => {
        pane.classList.toggle('active', pane.dataset.memoryPane === target);
      });
    });
  });

  // ---- 藏书印与完本书笺交互 ----
  const keepsakeSeal = document.getElementById('keepsake-seal');
  const previewSeals = document.querySelectorAll('.js-cover-seal');
  const hideReflection = document.getElementById('hide-reflection');
  const reflectionText = document.getElementById('keepsake-reflection');

  document.querySelectorAll('[data-seal-choice]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const val = btn.dataset.sealChoice;
      document.querySelectorAll('[data-seal-choice]').forEach((b) => {
        b.setAttribute('aria-pressed', String(b === btn));
      });
      if (keepsakeSeal) {
        if (val === 'NONE') {
          keepsakeSeal.style.display = 'none';
        } else {
          keepsakeSeal.style.display = 'inline-block';
          keepsakeSeal.textContent = val;
        }
      }
      previewSeals.forEach((el) => {
        if (val === 'NONE') {
          el.style.display = 'none';
        } else {
          el.style.display = 'inline-block';
          el.textContent = val;
        }
      });
    });
  });

  if (hideReflection && reflectionText) {
    hideReflection.addEventListener('change', () => {
      reflectionText.classList.toggle('hidden', hideReflection.checked);
    });
  }

  // ---- 一键复制命令 ----
  document.querySelectorAll('.copy-btn').forEach((btn) => {
    btn.addEventListener('click', async () => {
      const pre = btn.closest('.code-block');
      const code = pre ? pre.querySelector('code') : null;
      if (!code) return;
      try {
        await navigator.clipboard.writeText(code.textContent.trim());
        const prev = btn.textContent;
        btn.textContent = '已复制';
        setTimeout(() => { btn.textContent = prev; }, 1600);
      } catch (_) {
        btn.textContent = '请手动复制';
        setTimeout(() => { btn.textContent = '复制'; }, 1600);
      }
    });
  });

  // ---- 滚动渐入 ----
  const reveals = document.querySelectorAll('.reveal');
  if ('IntersectionObserver' in window && reveals.length > 0) {
    const observer = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.add('visible');
          observer.unobserve(entry.target);
        }
      });
    }, { threshold: 0.12, rootMargin: '0px 0px -32px 0px' });
    reveals.forEach((el) => observer.observe(el));
  } else {
    reveals.forEach((el) => el.classList.add('visible'));
  }
})();
