// ============================================================================
// 瑞行（RuiXing）官方网站交互逻辑
// 零第三方依赖 · 全量 28 款奇瑞官方棚拍车型 · 实时小组件与远控状态机
// ============================================================================

const PAINTS = [
  {
    id: 'star_silver',
    label: '星瀚银',
    hex: '#B8BDC5',
    glow: 'rgba(196, 204, 216, 0.24)',
    file: './assets/cars/car_a9l_star_silver.png',
  },
  {
    id: 'obsidian_black',
    label: '墨石黑',
    hex: '#1A1D21',
    glow: 'rgba(130, 140, 158, 0.20)',
    file: './assets/cars/car_a9l_obsidian_black.png',
  },
  {
    id: 'basalt_grey',
    label: '玄武灰',
    hex: '#5A6068',
    glow: 'rgba(142, 150, 162, 0.22)',
    file: './assets/cars/car_a9l_basalt_grey.png',
  },
  {
    id: 'aurora_green',
    label: '极光绿',
    hex: '#294A40',
    glow: 'rgba(66, 134, 112, 0.26)',
    file: './assets/cars/car_a9l_aurora_green.png',
  },
  {
    id: 'cherry_red',
    label: '车厘子红',
    hex: '#6F202A',
    glow: 'rgba(168, 52, 68, 0.26)',
    file: './assets/cars/car_a9l_cherry_red.png',
  },
  {
    id: 'couture_purple',
    label: '高定紫',
    hex: '#4B3D5D',
    glow: 'rgba(128, 104, 166, 0.26)',
    file: './assets/cars/car_a9l_couture_purple.png',
  },
];

const SERIES = [
  { id: 'fulwin', label: '风云' },
  { id: 'tiggo', label: '瑞虎' },
  { id: 'arrizo', label: '艾瑞泽' },
  { id: 'qq', label: 'QQ' },
];

const MODELS = [
  // 风云序列（6 款）
  { id: 'fulwin_a9l', label: '风云 A9L', series: 'fulwin', customPaint: true, file: './assets/cars/car_a9l_star_silver.png' },
  { id: 'fulwin_a9', label: '风云 A9', series: 'fulwin', file: './assets/cars/car_fulwin_a9.png' },
  { id: 'fulwin_t11', label: '风云 T11', series: 'fulwin', file: './assets/cars/car_fulwin_t11.png' },
  { id: 'fulwin_t9l', label: '风云 T9L', series: 'fulwin', file: './assets/cars/car_fulwin_t9l.png' },
  { id: 'fulwin_t9', label: '风云 T9', series: 'fulwin', file: './assets/cars/car_fulwin_t9.png' },
  { id: 'fulwin_t7', label: '风云 T7', series: 'fulwin', file: './assets/cars/car_fulwin_t7.png' },

  // 瑞虎序列（14 款）
  { id: 'tiggo9', label: '瑞虎 9', series: 'tiggo', file: './assets/cars/car_tiggo9.png' },
  { id: 'tiggo9x', label: '瑞虎 9X', series: 'tiggo', file: './assets/cars/car_tiggo9x.png' },
  { id: 'tiggo8_tiger', label: '瑞虎 8 虎款', series: 'tiggo', file: './assets/cars/car_tiggo8_tiger.png' },
  { id: 'tiggo8_leopard', label: '瑞虎 8 豹款', series: 'tiggo', file: './assets/cars/car_tiggo8_leopard.png' },
  { id: 'tiggo8_plus', label: '瑞虎 8 PLUS', series: 'tiggo', file: './assets/cars/car_tiggo8_plus.png' },
  { id: 'tiggo8_pro', label: '瑞虎 8 PRO', series: 'tiggo', file: './assets/cars/car_tiggo8_pro.png' },
  { id: 'tiggo8_zhuoyue', label: '瑞虎 8 卓越版', series: 'tiggo', file: './assets/cars/car_tiggo8_zhuoyue.png' },
  { id: 'tiggo7l', label: '瑞虎 7L', series: 'tiggo', file: './assets/cars/car_tiggo7l.png' },
  { id: 'tiggo7', label: '瑞虎 7', series: 'tiggo', file: './assets/cars/car_tiggo7.png' },
  { id: 'tiggo7_plus', label: '瑞虎 7 PLUS', series: 'tiggo', file: './assets/cars/car_tiggo7_plus.png' },
  { id: 'tiggo7_gaoneng', label: '瑞虎 7 高能版', series: 'tiggo', file: './assets/cars/car_tiggo7_gaoneng.png' },
  { id: 'tiggo5x', label: '瑞虎 5x 高能版', series: 'tiggo', file: './assets/cars/car_tiggo5x.png' },
  { id: 'tiggo5_yundong', label: '瑞虎 5 运动版', series: 'tiggo', file: './assets/cars/car_tiggo5_yundong.png' },
  { id: 'tiggo5x_zhuoyue', label: '瑞虎 5x 卓越版', series: 'tiggo', file: './assets/cars/car_tiggo5x_zhuoyue.png' },

  // 艾瑞泽序列（4 款）
  { id: 'arrizo8_pro', label: '艾瑞泽 8 PRO', series: 'arrizo', file: './assets/cars/car_arrizo8_pro.png' },
  { id: 'arrizo8', label: '艾瑞泽 8', series: 'arrizo', file: './assets/cars/car_arrizo8.png' },
  { id: 'arrizo7', label: '艾瑞泽 7', series: 'arrizo', file: './assets/cars/car_arrizo7.png' },
  { id: 'arrizo5', label: '艾瑞泽 5', series: 'arrizo', file: './assets/cars/car_arrizo5.png' },

  // QQ 新能源序列（4 款）
  { id: 'qq3', label: '全新 QQ3', series: 'qq', file: './assets/cars/car_qq3.png' },
  { id: 'qq_xiaomayi', label: 'QQ 小蚂蚁', series: 'qq', file: './assets/cars/car_qq_xiaomayi.png' },
  { id: 'qq_duomi', label: 'QQ 多米', series: 'qq', file: './assets/cars/car_qq_duomi.png' },
  { id: 'qq_bingqilin', label: 'QQ 冰淇淋', series: 'qq', file: './assets/cars/car_qq_bingqilin.png' },
];

const POWERTRAIN_DATA = {
  phev: {
    caption: '插混（PHEV）：左卡突出纯电续航与电量（充电态切换绿条与剩余时间），右卡直显综合与燃油拆解。',
    cards: [
      {
        title: '纯电续航',
        right: '电量 72%',
        value: '136',
        unit: 'km',
        percent: 72,
        charging: false,
        footLeft: '动态口径',
        footRight: '未插枪',
      },
      {
        title: '综合续航',
        right: '油量 22%',
        value: '431',
        unit: 'km',
        percent: 42,
        charging: false,
        footLeft: '其中燃油 295 km',
        footRight: 'PHEV',
      },
    ],
  },
  bev: {
    caption: '纯电（BEV）：零油箱与油耗字样。插枪快充时左卡高亮绿色进度条，直观显示剩余充满时间。',
    cards: [
      {
        title: '纯电续航',
        right: '充电中 · 82%',
        value: '468',
        unit: 'km',
        percent: 82,
        charging: true,
        footLeft: 'CLTC 口径',
        footRight: '约 24 分钟充满',
      },
      {
        title: '近期电耗',
        right: '电池 26°C',
        value: '13.4',
        unit: 'kWh',
        percent: 58,
        charging: false,
        footLeft: '百公里平均电耗',
        footRight: 'BEV',
      },
    ],
  },
  ice: {
    caption: '燃油（ICE）：纯净去除电池与充电文案，聚焦当前剩余燃油续航、油量百分比与百公里平均油耗。',
    cards: [
      {
        title: '燃油续航',
        right: '油量 74%',
        value: '612',
        unit: 'km',
        percent: 74,
        charging: false,
        footLeft: '估算剩余里程',
        footRight: 'ICE',
      },
      {
        title: '综合油耗',
        right: '总里程 1.8 万',
        value: '6.4',
        unit: 'L',
        percent: 48,
        charging: false,
        footLeft: '百公里平均油耗',
        footRight: '正常',
      },
    ],
  },
};

const WIDGET_SLOTS = [
  {
    id: 'lock_toggle',
    label: '锁车/解锁',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><rect x="5" y="11" width="14" height="9" rx="2.5"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/></svg>',
  },
  {
    id: 'climate',
    label: '空调',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M12 12c0-3 2.5-5 5-4 1.5.6 2 2.4 1 3.7-.8 1-2.5 1.3-6 .3zm0 0c3 0 5 2.5 4 5-.6 1.5-2.4 2-3.7 1-1-.8-1.3-2.5-.3-6zm0 0c0 3-2.5 5-5 4-1.5-.6-2-2.4-1-3.7.8-1 2.5-1.3 6-.3zm0 0c-3 0-5-2.5-4-5 .6-1.5 2.4-2 3.7-1 1 .8 1.3 2.5.3 6z" stroke-linejoin="round"/></svg>',
  },
  {
    id: 'tailgate',
    label: '尾门',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M4 15h15l1-3.5-3.2-1.5L13.5 7H9l-1 4-4 1v3z" stroke-linejoin="round"/><circle cx="7.5" cy="17" r="1.5"/><circle cx="16.5" cy="17" r="1.5"/><path d="M15 4l2.5 2.5" stroke-linecap="round"/></svg>',
  },
  {
    id: 'find_car',
    label: '寻车',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M5 10v4h3.5l4.5 3.5V6.5L8.5 10H5z" stroke-linejoin="round"/><path d="M16.5 9.2a4 4 0 0 1 0 5.6M19 6.8a7.5 7.5 0 0 1 0 10.4" stroke-linecap="round"/></svg>',
  },
  {
    id: 'windows',
    label: '关窗',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M4 18h16V8.5L14.5 5H6a2 2 0 0 0-2 2v11z" stroke-linejoin="round"/><path d="M12 15V9.5M9.5 11.8L12 9.3l2.5 2.5" stroke-linecap="round" stroke-linejoin="round"/></svg>',
  },
  {
    id: 'window_vent',
    label: '开窗透气',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M4 18h16V9.5L14.5 6H6a2 2 0 0 0-2 2v10z" stroke-linejoin="round"/><path d="M8 11.5h8M9.5 14.5h5" stroke-linecap="round"/></svg>',
  },
  {
    id: 'sentinel',
    label: '哨兵模式',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M12 3.5l7 3v5.2c0 4.4-2.9 7.5-7 8.8-4.1-1.3-7-4.4-7-8.8V6.5l7-3z" stroke-linejoin="round"/><circle cx="12" cy="11.5" r="2.2"/></svg>',
  },
  {
    id: 'front_defrost',
    label: '前挡除霜',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M4 16.5c2.2-1.6 5-2.5 8-2.5s5.8.9 8 2.5L17.5 8c-1.7-.9-3.6-1.4-5.5-1.4S8.2 7.1 6.5 8L4 16.5z" stroke-linejoin="round"/><path d="M9 17.5v3M12 17v3.5M15 17.5v3" stroke-linecap="round"/></svg>',
  },
  {
    id: 'steering_heat',
    label: '方向盘加热',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="2"/><path d="M4.6 10h14.8M12 14v6" stroke-linecap="round"/></svg>',
  },
  {
    id: 'charge_toggle',
    label: '启停充电',
    svg: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.75"><path d="M13 3L6.5 13H12l-1 8 6.5-10H12l1-8z" stroke-linejoin="round"/></svg>',
  },
];

// ============================================================================
// App State
// ============================================================================

const state = {
  selectedPaint: PAINTS[0],
  selectedSeries: 'fulwin',
  selectedModel: MODELS[0],
  selectedWidgetSlots: ['lock_toggle', 'climate', 'tailgate', 'find_car'],
  sim: {
    locked: true,
    climate: false,
    tailgateOpen: false,
    steeringHeat: false,
    sentinel: false,
    busy: false,
    pendingAction: null,
  },
};

const prefersReducedMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;

// ============================================================================
// 1. Mobile Nav Drawer & Adaptive Floating Pill Local Nav
// ============================================================================

function initNavigation() {
  const menuBtn = document.getElementById('mobileMenuToggle');
  const drawer = document.getElementById('mobileNavDrawer');
  const floatingNav = document.getElementById('floatingLocalNav');
  const heroEl = document.querySelector('.hero');
  const lightSections = Array.from(document.querySelectorAll('.surface-light'));

  if (menuBtn && drawer) {
    menuBtn.addEventListener('click', () => {
      const open = menuBtn.getAttribute('aria-expanded') === 'true';
      menuBtn.setAttribute('aria-expanded', String(!open));
      drawer.hidden = open;
    });

    drawer.querySelectorAll('a').forEach((link) => {
      link.addEventListener('click', () => {
        menuBtn.setAttribute('aria-expanded', 'false');
        drawer.hidden = true;
      });
    });
  }

  let ticking = false;
  const updateFloatingNav = () => {
    ticking = false;
    if (!floatingNav || !heroEl) return;

    const heroBottom = heroEl.getBoundingClientRect().bottom;
    const shouldShow = heroBottom < 180;
    floatingNav.classList.toggle('is-visible', shouldShow);
    floatingNav.setAttribute('aria-hidden', String(!shouldShow));

    // Automatically match light/dark polarity of section under y=48px (Apple 2026 signature)
    const probeY = 48;
    const isOverLight = lightSections.some((sec) => {
      const rect = sec.getBoundingClientRect();
      return rect.top <= probeY && rect.bottom >= probeY;
    });
    floatingNav.dataset.theme = isOverLight ? 'light' : 'dark';
  };

  window.addEventListener(
    'scroll',
    () => {
      if (!ticking) {
        ticking = true;
        requestAnimationFrame(updateFloatingNav);
      }
    },
    { passive: true },
  );
  updateFloatingNav();
}

// ============================================================================
// 2. Scroll Reveal Observer
// ============================================================================

function initScrollReveal() {
  const els = Array.from(document.querySelectorAll('.reveal'));
  if (prefersReducedMotion || !('IntersectionObserver' in window)) {
    return;
  }

  const observer = new IntersectionObserver(
    (entries) => {
      entries.forEach((entry) => {
        if (entry.isIntersecting) {
          entry.target.classList.remove('is-pending');
          entry.target.classList.add('is-inview');
          observer.unobserve(entry.target);
        }
      });
    },
    { threshold: 0.01, rootMargin: '0px 0px 100px 0px' },
  );

  els.forEach((el) => {
    const rect = el.getBoundingClientRect();
    if (rect.top > window.innerHeight + 60) {
      el.classList.add('is-pending');
      observer.observe(el);
    } else {
      el.classList.add('is-inview');
    }
  });
}

// ============================================================================
// 3. Highlights Carousel (#highlights)
// ============================================================================

function initHighlightsCarousel() {
  const track = document.getElementById('highlightsTrack');
  const cards = Array.from(document.querySelectorAll('.highlight-card'));
  const dots = Array.from(document.querySelectorAll('.carousel-dot'));
  const playBtn = document.getElementById('carouselPlayToggle');
  const iconPause = playBtn?.querySelector('.icon-pause');
  const iconPlay = playBtn?.querySelector('.icon-play');
  const demoToggle = document.getElementById('demoLiquidToggle');

  if (!track || cards.length === 0) return;

  let current = 0;
  let playing = !prefersReducedMotion;
  let timer = null;

  const syncPlayIcon = () => {
    if (!playBtn || !iconPause || !iconPlay) return;
    iconPause.hidden = !playing;
    iconPlay.hidden = playing;
    playBtn.setAttribute('aria-pressed', String(!playing));
    playBtn.setAttribute('aria-label', playing ? '暂停自动轮播' : '开始自动轮播');
  };

  const goTo = (index) => {
    current = (index + cards.length) % cards.length;
    const gap = 24;
    const cardWidth = cards[0].getBoundingClientRect().width;
    track.style.transform = `translate3d(${-current * (cardWidth + gap)}px, 0, 0)`;

    cards.forEach((card, i) => card.classList.toggle('is-active', i === current));
    dots.forEach((dot, i) => {
      const active = i === current;
      dot.classList.toggle('is-active', active);
      dot.setAttribute('aria-selected', String(active));
    });
  };

  const restartTimer = () => {
    clearInterval(timer);
    if (playing) {
      timer = setInterval(() => goTo(current + 1), 6200);
    }
  };

  dots.forEach((dot) => {
    dot.addEventListener('click', () => {
      goTo(Number(dot.dataset.goto));
      restartTimer();
    });
  });

  playBtn?.addEventListener('click', () => {
    playing = !playing;
    syncPlayIcon();
    restartTimer();
  });

  // Click inactive peeking card to focus it
  cards.forEach((card, idx) => {
    card.addEventListener('click', () => {
      if (idx !== current) {
        goTo(idx);
        restartTimer();
      }
    });
  });

  // Touch swipe
  let touchStartX = 0;
  track.addEventListener(
    'touchstart',
    (e) => {
      touchStartX = e.changedTouches[0].clientX;
    },
    { passive: true },
  );
  track.addEventListener(
    'touchend',
    (e) => {
      const dx = e.changedTouches[0].clientX - touchStartX;
      if (Math.abs(dx) > 45) {
        goTo(dx < 0 ? current + 1 : current - 1);
        restartTimer();
      }
    },
    { passive: true },
  );

  // Interactive Liquid Glass Toggle inside Slide 3
  demoToggle?.addEventListener('click', (e) => {
    e.stopPropagation();
    const next = !demoToggle.classList.contains('is-on');
    demoToggle.classList.toggle('is-on', next);
    demoToggle.setAttribute('aria-checked', String(next));
  });

  window.addEventListener('resize', () => goTo(current));

  syncPlayIcon();
  goTo(0);
  restartTimer();
}

// ============================================================================
// 4. Interactive Showroom Product Viewer (#showroom)
// ============================================================================

function syncGlobalVehicleDisplay(modelLabel, imageSrc, seriesLabel, footnoteText, glowColor) {
  const stageImg = document.getElementById('stageCarImage');
  const seriesBadge = document.getElementById('stageSeriesBadge');
  const modelCaption = document.getElementById('stageModelCaption');
  const carFootnote = document.getElementById('stageCarFootnote');
  const carGlow = document.getElementById('stageCarGlow');

  if (seriesBadge) seriesBadge.textContent = `${seriesLabel}序列`;
  if (modelCaption) modelCaption.textContent = modelLabel;
  if (carFootnote) carFootnote.textContent = footnoteText;
  if (carGlow && glowColor) {
    carGlow.style.background = `radial-gradient(ellipse at center, ${glowColor} 0%, transparent 70%)`;
  }

  if (stageImg) {
    const swap = () => {
      stageImg.src = imageSrc;
      stageImg.alt = `${modelLabel} 实车预览`;
    };
    if (prefersReducedMotion || stageImg.getAttribute('src') === imageSrc) {
      swap();
    } else {
      stageImg.classList.add('is-swapping');
      setTimeout(() => {
        swap();
        stageImg.onload = () => stageImg.classList.remove('is-swapping');
        setTimeout(() => stageImg.classList.remove('is-swapping'), 160);
      }, 150);
    }
  }

  // Sync live desktop widgets with the user's chosen Chery vehicle & paint!
  const shortModel = modelLabel.split(' · ')[0];
  document.querySelectorAll('[data-bind-model]').forEach((el) => {
    el.textContent = shortModel;
  });
  document.querySelectorAll('[data-bind-car-img]').forEach((img) => {
    img.src = imageSrc;
  });
}

function initShowroomViewer() {
  const groups = Array.from(document.querySelectorAll('.viewer-pill-group'));
  const paintSwatchesEl = document.getElementById('paintSwatches');
  const paintStatusText = document.getElementById('paintStatusText');
  const seriesSegEl = document.getElementById('seriesSegmented');
  const modelChipsEl = document.getElementById('modelChips');

  const stageCarView = document.getElementById('stageCarView');
  const stagePhoneView = document.getElementById('stagePhoneView');
  const stagePowertrainView = document.getElementById('stagePowertrainView');
  const stagePhoneImage = document.getElementById('stagePhoneImage');
  const stagePhoneCaption = document.getElementById('stagePhoneCaption');
  const telemetryPair = document.getElementById('telemetryPair');
  const powertrainCaption = document.getElementById('stagePowertrainCaption');

  const showStageMode = (mode) => {
    if (!stageCarView || !stagePhoneView || !stagePowertrainView) return;
    stageCarView.hidden = mode !== 'car';
    stagePhoneView.hidden = mode !== 'phone';
    stagePowertrainView.hidden = mode !== 'powertrain';
  };

  // Accordion triggers
  groups.forEach((group) => {
    const trigger = group.querySelector('.viewer-trigger');
    trigger?.addEventListener('click', () => {
      const panelName = group.dataset.viewerPanel;
      groups.forEach((g) => {
        const isTarget = g === group;
        g.classList.toggle('is-open', isTarget);
        g.querySelector('.viewer-trigger')?.setAttribute('aria-expanded', String(isTarget));
      });

      if (panelName === 'theme') {
        showStageMode('phone');
      } else if (panelName === 'powertrain') {
        showStageMode('powertrain');
      } else {
        showStageMode('car');
        if (panelName === 'paint') {
          state.selectedModel = MODELS[0];
          state.selectedSeries = 'fulwin';
          renderSeriesAndModels();
          applyPaint(state.selectedPaint);
        }
      }
    });
  });

  // Paint swatches (6 official Fulwin A9L paints)
  const applyPaint = (paint) => {
    state.selectedPaint = paint;
    state.selectedModel = MODELS[0];
    if (paintStatusText) paintStatusText.textContent = `${paint.label}。`;
    paintSwatchesEl?.querySelectorAll('.paint-swatch').forEach((btn) => {
      const active = btn.dataset.paintId === paint.id;
      btn.classList.toggle('is-selected', active);
      btn.setAttribute('aria-checked', String(active));
    });
    syncGlobalVehicleDisplay(
      `风云 A9L · ${paint.label}`,
      paint.file,
      '风云',
      `当前所示为${paint.label}风云 A9L。下方桌面小组件已实时联动更新。`,
      paint.glow,
    );
  };

  if (paintSwatchesEl) {
    paintSwatchesEl.innerHTML = '';
    PAINTS.forEach((paint) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `paint-swatch${paint.id === state.selectedPaint.id ? ' is-selected' : ''}`;
      btn.dataset.paintId = paint.id;
      btn.setAttribute('role', 'radio');
      btn.setAttribute('aria-checked', String(paint.id === state.selectedPaint.id));
      btn.setAttribute('aria-label', `风云 A9L ${paint.label}`);
      btn.title = paint.label;
      btn.innerHTML = `<span class="paint-swatch__core" style="background:${paint.hex}"></span>`;
      btn.addEventListener('click', () => applyPaint(paint));
      paintSwatchesEl.appendChild(btn);
    });
  }

  // 4 Series + 28 Official Chery Models
  function renderSeriesAndModels() {
    if (!seriesSegEl || !modelChipsEl) return;

    seriesSegEl.innerHTML = '';
    SERIES.forEach((s) => {
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `series-tab${s.id === state.selectedSeries ? ' is-active' : ''}`;
      btn.textContent = s.label;
      btn.setAttribute('role', 'tab');
      btn.setAttribute('aria-selected', String(s.id === state.selectedSeries));
      btn.addEventListener('click', () => {
        state.selectedSeries = s.id;
        const firstInSeries = MODELS.find((m) => m.series === s.id);
        if (firstInSeries) selectModel(firstInSeries);
        renderSeriesAndModels();
      });
      seriesSegEl.appendChild(btn);
    });

    modelChipsEl.innerHTML = '';
    MODELS.filter((m) => m.series === state.selectedSeries).forEach((m) => {
      const chip = document.createElement('button');
      chip.type = 'button';
      chip.className = `model-chip${m.id === state.selectedModel.id ? ' is-active' : ''}`;
      chip.textContent = m.label;
      chip.setAttribute('role', 'option');
      chip.setAttribute('aria-selected', String(m.id === state.selectedModel.id));
      chip.addEventListener('click', () => {
        selectModel(m);
        renderSeriesAndModels();
      });
      modelChipsEl.appendChild(chip);
    });
  }

  function selectModel(model) {
    state.selectedModel = model;
    const seriesName = SERIES.find((s) => s.id === model.series)?.label || '奇瑞';
    const file = model.customPaint ? state.selectedPaint.file : model.file;
    const label = model.customPaint ? `${model.label} · ${state.selectedPaint.label}` : model.label;
    const glow = model.customPaint ? state.selectedPaint.glow : 'rgba(180, 190, 206, 0.20)';
    syncGlobalVehicleDisplay(
      label,
      file,
      seriesName,
      `当前所示为${label}。全系 28 款官方前 3/4 透明底棚拍图同步覆盖首页与桌面小组件。`,
      glow,
    );
  }

  renderSeriesAndModels();

  // Phone Dark / Light Theme Switcher
  document.querySelectorAll('[data-phone-theme]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const mode = btn.dataset.phoneTheme;
      document.querySelectorAll('[data-phone-theme]').forEach((b) => {
        const active = b === btn;
        b.classList.toggle('is-active', active);
        b.setAttribute('aria-checked', String(active));
      });
      if (stagePhoneImage) {
        stagePhoneImage.src = mode === 'light' ? './assets/screens/home-light.png' : './assets/screens/home-dark.png';
      }
      if (stagePhoneCaption) {
        stagePhoneCaption.textContent =
          mode === 'light'
            ? '浅色银白模式：干净清透的日间展厅观感，WCAG AA 高对比度文字与原生液态玻璃底栏。'
            : '深色石墨模式：零阴影五阶色阶秩序，右侧实车留白、四格对称控车坞与悬浮液态玻璃底栏。';
      }
    });
  });

  // Three Powertrains Switcher
  const renderPowertrain = (key) => {
    const info = POWERTRAIN_DATA[key];
    if (!info || !telemetryPair) return;
    telemetryPair.innerHTML = info.cards
      .map(
        (c) => `
        <div class="telemetry-card">
          <div class="telemetry-card__top">
            <span>${c.title}</span>
            <span class="tabular-nums">${c.right}</span>
          </div>
          <div class="telemetry-card__val tabular-nums">${c.value}<span>${c.unit}</span></div>
          <div class="telemetry-bar">
            <div class="telemetry-bar__fill${c.charging ? ' telemetry-bar__fill--charging' : ''}" style="width:${c.percent}%"></div>
          </div>
          <div class="telemetry-card__foot">
            <span>${c.footLeft}</span>
            <span>${c.footRight}</span>
          </div>
        </div>
      `,
      )
      .join('');
    if (powertrainCaption) powertrainCaption.textContent = info.caption;
  };

  document.querySelectorAll('[data-powertrain]').forEach((btn) => {
    btn.addEventListener('click', () => {
      const key = btn.dataset.powertrain;
      document.querySelectorAll('[data-powertrain]').forEach((b) => {
        const active = b === btn;
        b.classList.toggle('is-active', active);
        b.setAttribute('aria-checked', String(active));
      });
      renderPowertrain(key);
    });
  });
  renderPowertrain('phev');
}

// ============================================================================
// 5. Interactive Remote Control & Zero-Retry Simulator (#control)
// ============================================================================

function initControlSimulator() {
  const dock = document.getElementById('simDock');
  const statusDot = document.getElementById('simStatusDot');
  const statusText = document.getElementById('simStatusText');
  const uncertainToggle = document.getElementById('simUncertainMode');
  const uncertainAlert = document.getElementById('uncertainAlert');
  const ticketIdEl = document.getElementById('uncertainTicketId');
  const pollOnlyBtn = document.getElementById('pollReceiptOnlyBtn');
  const timelineHint = document.getElementById('timelineHint');
  const phaseEls = Array.from(document.querySelectorAll('.phase-step'));

  if (!dock) return;

  const lockLabel = document.getElementById('simLockLabel');
  const climateLabel = document.getElementById('simClimateLabel');
  const tailgateLabel = document.getElementById('simTailgateLabel');
  const steeringLabel = document.getElementById('simSteeringLabel');
  const sentinelLabel = document.getElementById('simSentinelLabel');

  const setPhases = (activeIndex, warnMode = false) => {
    phaseEls.forEach((el, idx) => {
      el.classList.remove('is-active', 'is-done', 'is-warn');
      if (idx < activeIndex) {
        el.classList.add('is-done');
      } else if (idx === activeIndex) {
        el.classList.add(warnMode ? 'is-warn' : 'is-active');
      }
    });
  };

  const renderSimUI = (overrideNotice = null, dotKind = 'ok') => {
    const s = state.sim;
    dock.querySelector('[data-action="lock"]')?.classList.toggle('is-active', !s.locked);
    dock.querySelector('[data-action="climate"]')?.classList.toggle('is-active', s.climate);
    dock.querySelector('[data-action="tailgate"]')?.classList.toggle('is-active', s.tailgateOpen);
    dock.querySelector('[data-action="steering"]')?.classList.toggle('is-active', s.steeringHeat);
    dock.querySelector('[data-action="sentinel"]')?.classList.toggle('is-active', s.sentinel);

    if (lockLabel) lockLabel.textContent = s.locked ? '解锁' : '锁车';
    if (climateLabel) climateLabel.textContent = s.climate ? '空调 24°C' : '空调';
    if (tailgateLabel) tailgateLabel.textContent = s.tailgateOpen ? '关尾门' : '开尾门';
    if (steeringLabel) steeringLabel.textContent = s.steeringHeat ? '方向盘已开' : '方向盘加热';
    if (sentinelLabel) sentinelLabel.textContent = s.sentinel ? '哨兵值守中' : '哨兵模式';

    if (statusDot) {
      statusDot.className = `status-dot status-dot--${dotKind}`;
    }
    if (statusText) {
      if (overrideNotice) {
        statusText.textContent = overrideNotice;
      } else {
        const lockStr = s.locked ? '已上锁' : '未落锁';
        const acStr = s.climate ? '空调 24°C 运行中' : '车内 26°C';
        const trunkStr = s.tailgateOpen ? ' · 尾门已开' : '';
        statusText.textContent = `${lockStr} · ${acStr}${trunkStr} · 刚刚同步`;
      }
    }
  };

  const applyActionState = (action) => {
    const s = state.sim;
    if (action === 'lock') s.locked = !s.locked;
    if (action === 'climate') s.climate = !s.climate;
    if (action === 'tailgate') s.tailgateOpen = !s.tailgateOpen;
    if (action === 'steering') s.steeringHeat = !s.steeringHeat;
    if (action === 'sentinel') s.sentinel = !s.sentinel;
  };

  const actionNames = {
    lock: () => (state.sim.locked ? '解锁车门' : '锁闭车门'),
    climate: () => (state.sim.climate ? '关闭空调' : '开启空调 24°C'),
    tailgate: () => (state.sim.tailgateOpen ? '关闭电动尾门' : '开启电动尾门'),
    findcar: () => '寻车闪灯鸣笛',
    steering: () => (state.sim.steeringHeat ? '关闭方向盘加热' : '开启方向盘加热'),
    sentinel: () => (state.sim.sentinel ? '关闭哨兵模式' : '开启哨兵模式'),
  };

  const setButtonsDisabled = (disabled) => {
    dock.querySelectorAll('.sim-tile').forEach((btn) => {
      btn.disabled = disabled;
      if (!disabled) btn.classList.remove('is-busy');
    });
  };

  dock.querySelectorAll('.sim-tile').forEach((btn) => {
    btn.addEventListener('click', () => {
      if (state.sim.busy) return;
      const action = btn.dataset.action;
      const label = actionNames[action]?.() || '远程控车';

      state.sim.busy = true;
      state.sim.pendingAction = { action, label };
      if (uncertainAlert) uncertainAlert.hidden = true;
      setButtonsDisabled(true);
      btn.classList.add('is-busy');

      // Step 1: ACCEPTED
      setPhases(0);
      renderSimUI(`正在发送「${label}」 · 云端已受理`, 'ok');
      if (timelineHint) timelineHint.textContent = `controlFlow(${label})：已收到云端 A00079 受理，进入阶梯轮询。`;

      setTimeout(() => {
        // Step 2: INTERMEDIATE
        setPhases(1);
        renderSimUI(`「${label}」执行中 · 正在轮询车端回执`, 'ok');

        setTimeout(() => {
          if (uncertainToggle?.checked) {
            // Simulate CommandUncertainException: NEVER auto-retry physical action!
            const ticket = `TK-${Math.floor(1000 + Math.random() * 9000)}`;
            if (ticketIdEl) ticketIdEl.textContent = ticket;
            setPhases(1, true);
            renderSimUI(`「${label}」弱网回执超时 · 已拦截重复发送`, 'warn');
            if (timelineHint) {
              timelineHint.textContent = `捕获 CommandUncertainException（${ticket}）：物理动作绝不重发，等待用户点击「仅查回执」。`;
            }
            if (uncertainAlert) uncertainAlert.hidden = false;
            setButtonsDisabled(false);
            state.sim.busy = false;
            return;
          }

          // Step 3: SUCCESS
          setPhases(2);
          applyActionState(action);
          renderSimUI(`「${label}」已完成 · 正在回拉真车状态`, 'ok');

          setTimeout(() => {
            // Step 4: STATE_SYNCED
            setPhases(4);
            renderSimUI(null, state.sim.locked ? 'ok' : 'warn');
            if (timelineHint) {
              timelineHint.textContent = `STATE_SYNCED：真车状态与桌面小组件快照已同步对齐。`;
            }
            setButtonsDisabled(false);
            state.sim.busy = false;
            state.sim.pendingAction = null;
          }, 520);
        }, 680);
      }, 480);
    });
  });

  pollOnlyBtn?.addEventListener('click', () => {
    if (!state.sim.pendingAction) return;
    const { action, label } = state.sim.pendingAction;
    pollOnlyBtn.disabled = true;
    pollOnlyBtn.textContent = '查询回执中…';
    if (timelineHint) timelineHint.textContent = `调用 pollReceipt(ticket)：仅读取云端最终执行结果，零物理重发。`;

    setTimeout(() => {
      applyActionState(action);
      setPhases(4);
      if (uncertainAlert) uncertainAlert.hidden = true;
      pollOnlyBtn.disabled = false;
      pollOnlyBtn.textContent = '仅查回执';
      renderSimUI(null, state.sim.locked ? 'ok' : 'warn');
      if (timelineHint) timelineHint.textContent = `仅查回执确认「${label}」已成功执行，真车状态已同步。`;
      state.sim.pendingAction = null;
    }, 640);
  });

  renderSimUI();
}

// ============================================================================
// 6. Interactive Glance Widget Studio (#widgets)
// ============================================================================

function initWidgetStudio() {
  const wallpaper = document.getElementById('widgetWallpaper');
  const themeTabs = document.querySelectorAll('[data-wtheme]');
  const slotPillsEl = document.getElementById('slotPills');
  const slotCountEl = document.getElementById('slotCountLabel');
  const dashDock = document.getElementById('gwDashDock');
  const stripDock = document.getElementById('gwStripDock');

  themeTabs.forEach((btn) => {
    btn.addEventListener('click', () => {
      const theme = btn.dataset.wtheme;
      themeTabs.forEach((b) => {
        const active = b === btn;
        b.classList.toggle('is-active', active);
        b.setAttribute('aria-checked', String(active));
      });
      if (wallpaper) wallpaper.dataset.wtheme = theme;
    });
  });

  const renderWidgetDocks = () => {
    const selected = state.selectedWidgetSlots
      .map((id) => WIDGET_SLOTS.find((s) => s.id === id))
      .filter(Boolean);

    if (dashDock) {
      dashDock.innerHTML = selected
        .map(
          (slot) =>
            `<span class="gw-tile" title="${slot.label}" aria-label="${slot.label}">${slot.svg}</span>`,
        )
        .join('');
    }

    if (stripDock) {
      stripDock.innerHTML = selected
        .slice(0, 3)
        .map(
          (slot) =>
            `<span class="gw-strip-btn" title="${slot.label}" aria-label="${slot.label}">${slot.svg}</span>`,
        )
        .join('');
    }

    if (slotCountEl) {
      slotCountEl.textContent = `已选 ${selected.length} / 4`;
    }
  };

  const renderSlotPills = () => {
    if (!slotPillsEl) return;
    slotPillsEl.innerHTML = '';
    WIDGET_SLOTS.forEach((slot) => {
      const isSelected = state.selectedWidgetSlots.includes(slot.id);
      const btn = document.createElement('button');
      btn.type = 'button';
      btn.className = `slot-pill${isSelected ? ' is-selected' : ''}`;
      btn.setAttribute('aria-pressed', String(isSelected));
      btn.innerHTML = `${slot.svg}<span>${slot.label}</span>`;
      btn.addEventListener('click', () => {
        const idx = state.selectedWidgetSlots.indexOf(slot.id);
        if (idx >= 0) {
          if (state.selectedWidgetSlots.length > 1) {
            state.selectedWidgetSlots.splice(idx, 1);
          }
        } else {
          if (state.selectedWidgetSlots.length >= 4) {
            state.selectedWidgetSlots.shift();
          }
          state.selectedWidgetSlots.push(slot.id);
        }
        renderSlotPills();
        renderWidgetDocks();
      });
      slotPillsEl.appendChild(btn);
    });
  };

  renderSlotPills();
  renderWidgetDocks();

  // Apple .section-incentive circular '+' expand buttons
  document.querySelectorAll('.incentive-card').forEach((card) => {
    const btn = card.querySelector('.circle-plus-btn');
    const extra = card.querySelector('.incentive-card__extra');
    if (!btn || !extra) return;

    btn.addEventListener('click', () => {
      const expanded = btn.getAttribute('aria-expanded') === 'true';
      btn.setAttribute('aria-expanded', String(!expanded));
      extra.hidden = expanded;
    });
  });
}

// ============================================================================
// 7. Install Guide Modal & Safe Download Check
// ============================================================================

function initInstallModal() {
  const modal = document.getElementById('installModal');
  const openBtn = document.getElementById('openInstallGuideBtn');
  const footerBtn = document.getElementById('footerGuideTrigger');
  const closeBtn = document.getElementById('closeInstallModalBtn');
  const dismissBtn = document.getElementById('dismissInstallModalBtn');
  const apkBtn = document.getElementById('apkDownloadBtn');

  if (!modal) return;
  let lastTrigger = null;

  const openModal = (trigger) => {
    lastTrigger = trigger || document.activeElement;
    modal.hidden = false;
    document.body.style.overflow = 'hidden';
    closeBtn?.focus();
  };

  const closeModal = () => {
    modal.hidden = true;
    document.body.style.overflow = '';
    if (lastTrigger instanceof HTMLElement) lastTrigger.focus();
  };

  openBtn?.addEventListener('click', () => openModal(openBtn));
  footerBtn?.addEventListener('click', () => openModal(footerBtn));
  closeBtn?.addEventListener('click', closeModal);
  dismissBtn?.addEventListener('click', closeModal);

  modal.addEventListener('click', (e) => {
    if (e.target === modal) closeModal();
  });

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && !modal.hidden) closeModal();
  });

  // Check if APK asset is bundled on server before download; gracefully show guide if not yet uploaded
  apkBtn?.addEventListener('click', async (e) => {
    const href = apkBtn.getAttribute('href');
    if (!href) return;
    try {
      const res = await fetch(href, { method: 'HEAD' });
      if (!res.ok) {
        e.preventDefault();
        openModal(apkBtn);
      }
    } catch {
      // Allow browser native behavior on file:// or network edge cases
    }
  });
}

// ============================================================================
// Bootstrap
// ============================================================================

document.addEventListener('DOMContentLoaded', () => {
  initNavigation();
  initScrollReveal();
  initHighlightsCarousel();
  initShowroomViewer();
  initControlSimulator();
  initWidgetStudio();
  initInstallModal();
});
