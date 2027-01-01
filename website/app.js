// Lektvo 官网交互脚本（零外部依赖 · Edition + Mono）

(() => {
  const READER_THEMES = {
    WHITE:     { label: '纯白',   bg: '#FFFFFF', text: '#141416', accent: '#121214', divider: 'rgba(18, 18, 20, 0.09)', selectBg: '#121214', selectInk: '#FFFFFF', sheetBg: '#1B1B1F', sheetInk: '#F2F2F3' },
    PAPER:     { label: '羊皮纸', bg: '#F7F2E7', text: '#2B2620', accent: '#30594B', divider: 'rgba(43, 38, 32, 0.12)', selectBg: '#2B2620', selectInk: '#F7F2E7', sheetBg: '#26221C', sheetInk: '#F5EFE2' },
    GREEN:     { label: '护眼',   bg: '#CCE8CF', text: '#22301F', accent: '#2D6A3B', divider: 'rgba(34, 48, 31, 0.12)', selectBg: '#22301F', selectInk: '#E3F4E5', sheetBg: '#1E2A1C', sheetInk: '#E2EFE3' },
    WARM_GRAY: { label: '暖灰',   bg: '#E7E3DC', text: '#2A2A28', accent: '#5A5246', divider: 'rgba(42, 42, 40, 0.12)', selectBg: '#2A2A28', selectInk: '#F2EFEA', sheetBg: '#242422', sheetInk: '#EFECE6' },
    NIGHT:     { label: '夜灰',   bg: '#101011', text: '#CBCBCD', accent: '#FF735C', divider: 'rgba(203, 203, 205, 0.12)', selectBg: '#E4E4E8', selectInk: '#101011', sheetBg: '#1F1F22', sheetInk: '#F2F2F3' },
    BLACK:     { label: '纯黑',   bg: '#000000', text: '#B9BDB6', accent: '#FF735C', divider: 'rgba(185, 189, 182, 0.14)', selectBg: '#D8DCD5', selectInk: '#000000', sheetBg: '#17171A', sheetInk: '#EBECE8' },
  };

  // 取自 domain/reader/ReaderSettings.kt LayoutPreset
  const PRESETS = {
    COMPACT: { size: 17, leading: 1.4, gap: 6, margin: 18 },
    COMFORT: { size: 19, leading: 1.6, gap: 8, margin: 24 },
    RELAXED: { size: 21, leading: 1.8, gap: 12, margin: 28 },
  };

  const JOURNEY_STEPS = [
    {
      num: '01',
      title: '彩色书架',
      light: './assets/edition/cover.webp',
      dark: './assets/edition/coverDark.webp',
      caption: '横滑切换在读书时，主色、大字、章名与本轮阅读时间同步切换；夜间模式将高亮色收至局部，避免大面积眩光。',
    },
    {
      num: '02',
      title: '原位前情短摘',
      light: './assets/edition/recap.webp',
      dark: null,
      caption: '七天前读过的原文与留意的「缺角铜印」在封面背后原位展开，续读按钮留在原处不跳动，随时进入完整回顾。',
    },
    {
      num: '03',
      title: '黑白沉浸正文',
      light: './assets/edition/reading.webp',
      dark: './assets/edition/readingDark.webp',
      caption: '移除章首印章与多余装饰，正文回归纯白或中性夜灰底色；页眉统一显示当前章节名，轻点中部呼出紧凑工具栏。',
    },
    {
      num: '04',
      title: '反色选词',
      light: './assets/edition/select.webp',
      dark: null,
      caption: '长按选中遗忘的人名「沈砚」，反色选区上方直接提供回溯、加入留意、眉批与复制，不遮挡正在阅读的段落。',
    },
    {
      num: '05',
      title: '人物回溯浮页',
      light: './assets/edition/recall.webp',
      dark: './assets/edition/recallDark.webp',
      caption: '原句留在上半屏，底部四成高度先呈现已核实的最近与最早已读出处，严守防剧透边界，支持查看全部出处或加入留意。',
    },
    {
      num: '06',
      title: '临时回看与一步返回',
      light: './assets/edition/passage.webp',
      dark: null,
      caption: '只读回看第 113 章原文期间暂停计时与已读采样；点底部「回到第 128 章」一次收起回看、结果与选区，回到发起字符。',
    },
  ];

  const POSTER_BOOKS = {
    lychee: {
      title: '长安的荔枝',
      author: '马伯庸',
      art: '荔',
      date: '2026.12.22',
      days: '4 天',
      hours: '3 小时 12 分',
      notes: '1 条',
      start: '2026.12.19',
      end: '2026.12.22',
      reflection: '合上书时，我在地图上沿着驿路从岭南走到了长安。',
    },
    mujiang: {
      title: '暮江录',
      author: '林叙',
      art: '暮',
      date: '2026.12.29',
      days: '26 天',
      hours: '19 小时 45 分',
      notes: '14 条',
      start: '2026.12.03',
      end: '2026.12.29',
      reflection: '风雪夜渡口的半张船票，隔了一百多章才与那枚缺角铜印严丝合缝地对上。',
    },
    cosmos: {
      title: '深空彼岸',
      author: '辰东',
      art: '深',
      date: '2026.11.18',
      days: '41 天',
      hours: '34 小时 08 分',
      notes: '9 条',
      start: '2026.10.08',
      end: '2026.11.18',
      reflection: '攒了两个月连载一口气看完，深夜翻页时黑白正文特别安静。',
    },
  };

  // ---- 日间 / 夜间模式切换 ----
  const root = document.documentElement;
  const themeToggle = document.getElementById('theme-toggle');
  const themeLabel = document.getElementById('theme-label');
  const sunIcon = document.getElementById('icon-sun');
  const moonIcon = document.getElementById('icon-moon');

  let heroShelfVariant = 'cover';
  let journeyIndex = 0;
  let journeyDarkPreview = false;

  function syncHeroImages() {
    const isDark = root.getAttribute('data-theme') === 'dark';
    const shelfImg = document.getElementById('hero-shelf-img');
    const readingImg = document.getElementById('hero-reading-img');
    const recallImg = document.getElementById('hero-recall-img');

    if (shelfImg) {
      if (heroShelfVariant === 'cover') {
        shelfImg.src = isDark ? './assets/edition/coverDark.webp' : './assets/edition/cover.webp';
      } else if (heroShelfVariant === 'recap') {
        shelfImg.src = './assets/edition/recap.webp';
      } else {
        shelfImg.src = './assets/edition/other.webp';
      }
    }
    if (readingImg) {
      readingImg.src = isDark ? readingImg.dataset.dark : readingImg.dataset.light;
    }
    if (recallImg) {
      recallImg.src = isDark ? recallImg.dataset.dark : recallImg.dataset.light;
    }
  }

  function applySiteTheme(theme) {
    const isDark = theme === 'dark';
    root.setAttribute('data-theme', isDark ? 'dark' : 'light');
    if (themeLabel) themeLabel.textContent = isDark ? '日间模式' : '夜间模式';
    if (sunIcon && moonIcon) {
      sunIcon.style.display = isDark ? 'block' : 'none';
      moonIcon.style.display = isDark ? 'none' : 'block';
    }
    syncHeroImages();
    journeyDarkPreview = isDark;
    renderJourney();
    try { localStorage.setItem('lektvo-site-theme', theme); } catch (_) {}
  }

  if (themeToggle) {
    themeToggle.addEventListener('click', () => {
      const next = root.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
      applySiteTheme(next);
    });
  }

  // Hero 书架态切换
  document.querySelectorAll('[data-hero-shelf]').forEach((btn) => {
    btn.addEventListener('click', () => {
      heroShelfVariant = btn.dataset.heroShelf;
      document.querySelectorAll('[data-hero-shelf]').forEach((b) => {
        b.setAttribute('aria-pressed', String(b === btn));
      });
      syncHeroImages();
    });
  });

  // ---- Edition + Mono 6 步阅读路径 ----
  const journeyImg = document.getElementById('journey-img');
  const journeyCounter = document.getElementById('journey-counter');
  const journeyCaption = document.getElementById('journey-caption');
  const journeyModeBtn = document.getElementById('journey-mode-btn');
  const journeyPrev = document.getElementById('journey-prev');
  const journeyNext = document.getElementById('journey-next');

  function renderJourney() {
    const step = JOURNEY_STEPS[journeyIndex];
    if (!step) return;
    const hasDark = Boolean(step.dark);
    const useDark = hasDark && journeyDarkPreview;

    if (journeyImg) {
      journeyImg.src = useDark ? step.dark : step.light;
      journeyImg.alt = `Lektvo · ${step.title}`;
    }
    if (journeyCounter) {
      journeyCounter.textContent = `${step.num} / 06 · ${step.title}${useDark ? '（夜间）' : ''}`;
    }
    if (journeyCaption) {
      journeyCaption.textContent = step.caption;
    }
    if (journeyModeBtn) {
      journeyModeBtn.style.display = hasDark ? 'inline-flex' : 'none';
      journeyModeBtn.setAttribute('aria-pressed', String(useDark));
      journeyModeBtn.textContent = useDark ? '切回日间态' : '查看夜间态';
    }
    document.querySelectorAll('[data-journey]').forEach((btn) => {
      btn.setAttribute('aria-selected', String(Number(btn.dataset.journey) === journeyIndex));
    });
  }

  document.querySelectorAll('[data-journey]').forEach((btn) => {
    btn.addEventListener('click', () => {
      journeyIndex = Number(btn.dataset.journey);
      renderJourney();
    });
  });

  if (journeyModeBtn) {
    journeyModeBtn.addEventListener('click', () => {
      journeyDarkPreview = !journeyDarkPreview;
      renderJourney();
    });
  }

  if (journeyPrev) {
    journeyPrev.addEventListener('click', () => {
      journeyIndex = (journeyIndex - 1 + JOURNEY_STEPS.length) % JOURNEY_STEPS.length;
      renderJourney();
    });
  }

  if (journeyNext) {
    journeyNext.addEventListener('click', () => {
      journeyIndex = (journeyIndex + 1) % JOURNEY_STEPS.length;
      renderJourney();
    });
  }

  // ---- 更多界面灯箱 ----
  const lightbox = document.getElementById('lightbox');
  const lightboxImg = document.getElementById('lightbox-img');
  const lightboxTitle = document.getElementById('lightbox-title');
  const lightboxDesc = document.getElementById('lightbox-desc');
  const lightboxClose = document.getElementById('lightbox-close');
  const lightboxBackdrop = document.getElementById('lightbox-backdrop');

  function openLightbox(src, title, desc) {
    if (!lightbox || !lightboxImg) return;
    lightboxImg.src = src;
    lightboxImg.alt = `Lektvo · ${title}`;
    if (lightboxTitle) lightboxTitle.textContent = title;
    if (lightboxDesc) lightboxDesc.textContent = desc;
    lightbox.classList.add('open');
    lightbox.setAttribute('aria-hidden', 'false');
    document.body.style.overflow = 'hidden';
  }

  function closeLightbox() {
    if (!lightbox) return;
    lightbox.classList.remove('open');
    lightbox.setAttribute('aria-hidden', 'true');
    document.body.style.overflow = '';
  }

  document.querySelectorAll('.screen-card').forEach((card) => {
    card.addEventListener('click', () => {
      openLightbox(card.dataset.screenSrc, card.dataset.screenTitle, card.dataset.screenDesc);
    });
  });

  if (lightboxClose) lightboxClose.addEventListener('click', closeLightbox);
  if (lightboxBackdrop) lightboxBackdrop.addEventListener('click', closeLightbox);
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && lightbox && lightbox.classList.contains('open')) {
      closeLightbox();
    }
  });

  // ---- 交互式排版工坊 ----
  const screen = document.getElementById('reader-screen');
  const readerBody = document.getElementById('reader-body');
  const readerModeTag = document.getElementById('reader-mode-tag');
  const readerChapterHead = document.getElementById('reader-chapter-head');
  const readerFootRight = document.getElementById('reader-foot-right');
  const sizeInput = document.getElementById('ctrl-size');
  const leadingInput = document.getElementById('ctrl-leading');
  const indentInput = document.getElementById('ctrl-indent');
  const sizeVal = document.getElementById('val-size');
  const leadingVal = document.getElementById('val-leading');
  const indentVal = document.getElementById('val-indent');
  const fullscreenInput = document.getElementById('ctrl-fullscreen');

  const state = {
    theme: 'WHITE',
    font: 'SONG',
    flip: '覆盖',
    size: 19,
    leading: 1.6,
    gap: 8,
    margin: 24,
    indent: 2,
    fullscreen: false,
  };

  function renderReader() {
    if (!screen || !readerBody) return;
    const t = READER_THEMES[state.theme];
    screen.style.backgroundColor = t.bg;
    screen.style.color = t.text;
    screen.style.setProperty('--reader-accent', t.accent);
    screen.style.setProperty('--reader-divider', t.divider);
    screen.style.setProperty('--reader-select-bg', t.selectBg);
    screen.style.setProperty('--reader-select-ink', t.selectInk);
    screen.style.setProperty('--reader-sheet-bg', t.sheetBg);
    screen.style.setProperty('--reader-sheet-ink', t.sheetInk);
    screen.classList.toggle('is-fullscreen', state.fullscreen);

    readerBody.style.fontFamily = state.font === 'SONG' ? 'var(--font-serif)' : 'var(--font-sans)';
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

  if (sizeInput) sizeInput.addEventListener('input', () => { state.size = Number(sizeInput.value); renderReader(); });
  if (leadingInput) leadingInput.addEventListener('input', () => { state.leading = Number(leadingInput.value); renderReader(); });
  if (indentInput) indentInput.addEventListener('input', () => { state.indent = Number(indentInput.value); renderReader(); });
  if (fullscreenInput) fullscreenInput.addEventListener('change', () => { state.fullscreen = fullscreenInput.checked; renderReader(); });

  renderReader();

  // 人物回溯浮页 & 跳章撤回演示
  const clueTrigger = document.getElementById('clue-trigger');
  const recallSheet = document.getElementById('recall-sheet');
  const closeRecall = document.getElementById('close-recall');
  const btnSimRecall = document.getElementById('btn-sim-recall');
  const btnSimJump = document.getElementById('btn-sim-jump');
  const jumpUndoBar = document.getElementById('jump-undo-bar');
  const undoJumpBtn = document.getElementById('undo-jump-btn');

  function openRecall() {
    if (jumpUndoBar) jumpUndoBar.classList.remove('show');
    if (clueTrigger) clueTrigger.classList.add('is-selected');
    if (recallSheet) recallSheet.classList.add('show');
  }

  function hideRecall() {
    if (clueTrigger) clueTrigger.classList.remove('is-selected');
    if (recallSheet) recallSheet.classList.remove('show');
  }

  if (clueTrigger) {
    clueTrigger.addEventListener('click', openRecall);
    clueTrigger.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' || e.key === ' ') {
        e.preventDefault();
        openRecall();
      }
    });
  }
  if (btnSimRecall) btnSimRecall.addEventListener('click', openRecall);
  if (closeRecall) closeRecall.addEventListener('click', hideRecall);

  if (btnSimJump && jumpUndoBar) {
    btnSimJump.addEventListener('click', () => {
      hideRecall();
      if (readerChapterHead) readerChapterHead.textContent = '第 135 章 渡口钟声';
      if (readerFootRight) readerFootRight.textContent = '1 / 28 · 45%';
      jumpUndoBar.classList.add('show');
    });
  }

  if (undoJumpBtn && jumpUndoBar) {
    undoJumpBtn.addEventListener('click', () => {
      if (readerChapterHead) readerChapterHead.textContent = '第 128 章 风雪夜归人';
      if (readerFootRight) readerFootRight.textContent = '12 / 32 · 42%';
      jumpUndoBar.classList.remove('show');
    });
  }

  // ---- 装帧完本书笺交互 ----
  const editionPoster = document.getElementById('edition-poster');
  const posterTitle = document.getElementById('poster-title');
  const posterAuthor = document.getElementById('poster-author');
  const posterArt = document.getElementById('poster-art');
  const posterDate = document.getElementById('poster-date');
  const posterDays = document.getElementById('poster-days');
  const posterHours = document.getElementById('poster-hours');
  const posterNotes = document.getElementById('poster-notes');
  const posterStart = document.getElementById('poster-start');
  const posterEnd = document.getElementById('poster-end');
  const posterReflection = document.getElementById('poster-reflection');
  const posterRound = document.getElementById('poster-round');
  const posterReflectionWrap = document.getElementById('poster-reflection-wrap');
  const hideReflection = document.getElementById('hide-reflection');

  document.querySelectorAll('[data-poster-book]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const key = btn.dataset.posterBook;
      const book = POSTER_BOOKS[key];
      if (!book || !editionPoster) return;
      editionPoster.setAttribute('data-edition', key);
      if (posterTitle) posterTitle.textContent = book.title;
      if (posterAuthor) posterAuthor.textContent = book.author;
      if (posterArt) posterArt.textContent = book.art;
      if (posterDate) posterDate.textContent = book.date;
      if (posterDays) posterDays.textContent = book.days;
      if (posterHours) posterHours.textContent = book.hours;
      if (posterNotes) posterNotes.textContent = book.notes;
      if (posterStart) posterStart.textContent = book.start;
      if (posterEnd) posterEnd.textContent = book.end;
      if (posterReflection) posterReflection.textContent = book.reflection;

      document.querySelectorAll('[data-poster-book]').forEach((b) => {
        b.setAttribute('aria-pressed', String(b === btn));
      });
    });
  });

  document.querySelectorAll('[data-round-choice]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const val = btn.dataset.roundChoice;
      document.querySelectorAll('[data-round-choice]').forEach((b) => {
        b.setAttribute('aria-pressed', String(b === btn));
      });
      if (!posterRound) return;
      if (val === 'NONE') {
        posterRound.style.display = 'none';
      } else {
        posterRound.style.display = 'inline-block';
        posterRound.textContent = val;
      }
    });
  });

  if (hideReflection && posterReflectionWrap) {
    hideReflection.addEventListener('change', () => {
      posterReflectionWrap.classList.toggle('hidden', hideReflection.checked);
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

  // ---- 滚动渐入（仅对首屏下方元素启用，避免跳锚点或快滚时留白） ----
  const reveals = document.querySelectorAll('.reveal');
  if ('IntersectionObserver' in window && reveals.length > 0 && !window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    const observer = new IntersectionObserver((entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting || entry.boundingClientRect.top < window.innerHeight) {
          entry.target.classList.remove('is-pending');
          entry.target.classList.add('visible');
          observer.unobserve(entry.target);
        }
      });
    }, { threshold: 0, rootMargin: '80px 0px 80px 0px' });

    reveals.forEach((el) => {
      const rect = el.getBoundingClientRect();
      if (rect.top > window.innerHeight + 40) {
        el.classList.add('is-pending');
        observer.observe(el);
      } else {
        el.classList.add('visible');
      }
    });
  }

  // 初始化主题与视图
  let savedTheme = null;
  try { savedTheme = localStorage.getItem('lektvo-site-theme'); } catch (_) {}
  applySiteTheme(savedTheme === 'dark' ? 'dark' : 'light');
})();
