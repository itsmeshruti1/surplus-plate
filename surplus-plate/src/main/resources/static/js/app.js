/**
 * Surplus Plate - Interactive Client Scripts
 * Handles:
 *  1. Theme Toggling (Light / Dark Mode with persistent localStorage)
 *  2. Mobile Navigation Toggle
 *  3. Instant Client-Side Category Filtering & Live Search (zero-scroll jump)
 *  4. Live Statistics Counting
 *  5. Flash Alerts Dismissal
 *  6. Smooth Anchor Navigation
 *  8. Real-Time Notification Client (SSE Stream & Polling Fallback, Bell Dropdown, Mark-as-read)
 */

document.addEventListener('DOMContentLoaded', () => {
  initTheme();
  initMobileNav();
  initFoodFiltering();
  initStats();
  initFlashDismiss();
  initSmoothScroll();
  initNotificationClient();
  initQuantitySelectors();
});

/* ==========================================================================
   1. Theme Management (Dark / Light Mode)
   ========================================================================== */
function initTheme() {
  const themeToggle = document.getElementById('theme-toggle');
  if (!themeToggle) return;

  const savedTheme = localStorage.getItem('surplus_plate_theme') || 'light';
  applyTheme(savedTheme);

  themeToggle.addEventListener('click', () => {
    const currentTheme = document.documentElement.getAttribute('data-theme') || 'light';
    const nextTheme = currentTheme === 'dark' ? 'light' : 'dark';
    applyTheme(nextTheme);
  });
}

function applyTheme(theme) {
  document.documentElement.setAttribute('data-theme', theme);
  localStorage.setItem('surplus_plate_theme', theme);

  const themeToggle = document.getElementById('theme-toggle');
  if (themeToggle) {
    const isDark = theme === 'dark';
    window.SurplusI18n.attr(themeToggle,'aria-label', isDark ? 'Switch to light mode' : 'Switch to dark mode');
    window.SurplusI18n.attr(themeToggle,'title', isDark ? 'Switch to light mode' : 'Switch to dark mode');
    
    const sunIcon = /** @type {SVGElement} */ (themeToggle.querySelector('.theme-icon-sun'));
    const moonIcon = /** @type {SVGElement} */ (themeToggle.querySelector('.theme-icon-moon'));
    const themeLabel = themeToggle.querySelector('.theme-label');
    
    if (sunIcon && moonIcon) {
      if (isDark) {
        sunIcon.style.display = 'block';
        moonIcon.style.display = 'none';
      } else {
        sunIcon.style.display = 'none';
        moonIcon.style.display = 'block';
      }
    }
    
    if (themeLabel) {
      window.SurplusI18n.text(themeLabel,isDark ? 'Light' : 'Dark');
    }
  }
}

/* ==========================================================================
   2. Mobile Navigation Toggle
   ========================================================================== */
function initMobileNav() {
  const toggleBtn = document.getElementById('mobile-nav-toggle');
  const navMenu = document.getElementById('nav-menu');
  if (!toggleBtn || !navMenu) return;

  toggleBtn.addEventListener('click', () => {
    const isExpanded = toggleBtn.getAttribute('aria-expanded') === 'true';
    toggleBtn.setAttribute('aria-expanded', String(!isExpanded));
    navMenu.classList.toggle('nav-open');
    document.body.classList.toggle('menu-open', !isExpanded);
  });

  navMenu.querySelectorAll('a').forEach(link => {
    link.addEventListener('click', () => {
      toggleBtn.setAttribute('aria-expanded', 'false');
      navMenu.classList.remove('nav-open');
      document.body.classList.remove('menu-open');
    });
  });

  document.addEventListener('click', (e) => {
    if (!(e.target instanceof Node)) return;
    if (!navMenu.contains(e.target) && !toggleBtn.contains(e.target) && navMenu.classList.contains('nav-open')) {
      toggleBtn.setAttribute('aria-expanded', 'false');
      navMenu.classList.remove('nav-open');
      document.body.classList.remove('menu-open');
    }
  });
}

/* ==========================================================================
   3. Unified Instant Food Filtering (Category + Search)
   ========================================================================== */
function initFoodFiltering() {
  const filterButtons = document.querySelectorAll('.filter-btn');
  const searchInput = /** @type {HTMLInputElement} */ (document.getElementById('food-search-input'));
  const clearSearchBtn = document.getElementById('search-clear-btn');
  const resetBtn = document.getElementById('search-reset-btn');
  const emptyState = document.getElementById('search-empty-state');
  const resultsCounter = document.getElementById('search-results-counter');
  const cards = document.querySelectorAll('.food-card');

  if (cards.length === 0) return;

  let currentCategory = 'all';
  const initiallyActiveBtn = document.querySelector('.filter-btn.active');
  if (initiallyActiveBtn) {
    const cat = initiallyActiveBtn.getAttribute('data-category')?.toLowerCase().trim();
    if (cat && cat !== 'all') {
      currentCategory = cat;
    }
  }

  let currentSearchQuery = searchInput ? searchInput.value.toLowerCase().trim() : '';

  const applyFilters = () => {
    let visibleCount = 0;

    cards.forEach(card => {
      const cardCategory = card.getAttribute('data-category')?.toLowerCase().trim() || '';
      const categoryMatches = (currentCategory === 'all' || cardCategory === currentCategory);

      let searchMatches = true;
      if (currentSearchQuery) {
        const title = card.querySelector('.card-food-title')?.textContent?.toLowerCase() || '';
        const donor = card.querySelector('.card-donor-name')?.textContent?.toLowerCase() || '';
        const category = card.querySelector('.card-category-badge')?.textContent?.toLowerCase() || '';
        const allergens = card.querySelector('.card-allergens-text')?.textContent?.toLowerCase() || '';
        const storage = card.querySelector('.card-storage-text')?.textContent?.toLowerCase() || '';
        const address = card.querySelector('.card-address-text')?.textContent?.toLowerCase() || '';

        searchMatches = title.includes(currentSearchQuery) || 
                        donor.includes(currentSearchQuery) || 
                        category.includes(currentSearchQuery) || 
                        allergens.includes(currentSearchQuery) ||
                        storage.includes(currentSearchQuery) ||
                        address.includes(currentSearchQuery);
      }

      if (categoryMatches && searchMatches) {
        card.classList.remove('search-hidden');
        visibleCount++;
      } else {
        card.classList.add('search-hidden');
      }
    });

    if (clearSearchBtn) {
      clearSearchBtn.style.display = currentSearchQuery.length > 0 ? 'inline-flex' : 'none';
    }

    if (emptyState) {
      if (visibleCount === 0 && cards.length > 0) {
        emptyState.style.display = 'flex';
        const queryPlaceholder = emptyState.querySelector('.empty-query-text');
        if (queryPlaceholder) {
          if (currentSearchQuery && currentCategory !== 'all') {
            window.SurplusI18n.text(queryPlaceholder,'“{0}” in category {1}',() => [currentSearchQuery,window.SurplusI18n.t(currentCategory[0].toUpperCase()+currentCategory.slice(1))]);
          } else if (currentSearchQuery) {
            window.SurplusI18n.text(queryPlaceholder,'“{0}”',[currentSearchQuery]);
          } else {
            window.SurplusI18n.text(queryPlaceholder,'in category “{0}”',() => [window.SurplusI18n.t(currentCategory[0].toUpperCase()+currentCategory.slice(1))]);
          }
        }
      } else {
        emptyState.style.display = 'none';
      }
    }

    if (resultsCounter) {
      if (currentSearchQuery || currentCategory !== 'all') {
        const categoryLabel = currentCategory === 'all' ? 'All Foods' : (currentCategory.charAt(0).toUpperCase() + currentCategory.slice(1));
        window.SurplusI18n.text(resultsCounter,'Showing {0} of {1} donations ({2})',() => [window.SurplusI18n.formatNumber(visibleCount),window.SurplusI18n.formatNumber(cards.length),window.SurplusI18n.t(categoryLabel)]);
        resultsCounter.style.display = 'block';
      } else {
        resultsCounter.style.display = 'none';
      }
    }
  };

  filterButtons.forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();

      const selectedCategory = btn.getAttribute('data-category')?.toLowerCase().trim() || 'all';
      currentCategory = selectedCategory;

      filterButtons.forEach(b => {
        b.classList.remove('active');
        b.setAttribute('aria-pressed', 'false');
      });
      btn.classList.add('active');
      btn.setAttribute('aria-pressed', 'true');

      document.querySelectorAll('.claim-form input[name="category"]').forEach(input => {
        if (!(input instanceof HTMLInputElement)) return;
        input.value = currentCategory === 'all' ? '' : btn.getAttribute('data-category');
      });

      applyFilters();
    });
  });

  if (searchInput) {
    searchInput.addEventListener('input', () => {
      currentSearchQuery = searchInput.value.toLowerCase().trim();
      applyFilters();
    });
  }

  if (clearSearchBtn) {
    clearSearchBtn.addEventListener('click', () => {
      searchInput.value = '';
      currentSearchQuery = '';
      searchInput.focus();
      applyFilters();
    });
  }

  if (resetBtn) {
    resetBtn.addEventListener('click', () => {
      if (searchInput) searchInput.value = '';
      currentSearchQuery = '';
      currentCategory = 'all';

      filterButtons.forEach(b => {
        const cat = b.getAttribute('data-category')?.toLowerCase().trim();
        if (cat === 'all' || !cat) {
          b.classList.add('active');
          b.setAttribute('aria-pressed', 'true');
        } else {
          b.classList.remove('active');
          b.setAttribute('aria-pressed', 'false');
        }
      });

      document.querySelectorAll('.claim-form input[name="category"]').forEach(input => {
        if (!(input instanceof HTMLInputElement)) return;
        input.value = '';
      });

      applyFilters();
    });
  }

  if (currentCategory !== 'all') {
    applyFilters();
  }
}

/* ==========================================================================
   4. Live Stats Verification
   ========================================================================== */
function initStats() {
  const cards = document.querySelectorAll('.food-card');
  if (cards.length === 0) return;

  let availableCount = 0;
  let reservedCount = 0;

  cards.forEach(card => {
    if (card.classList.contains('reserved')) {
      reservedCount++;
    } else if (!card.classList.contains('card-expired')) {
      availableCount++;
    }
  });

  const availableElem = document.getElementById('stat-available');
  const reservedElem = document.getElementById('stat-reserved');

  if (availableElem) window.SurplusI18n.number(availableElem,availableCount);
  if (reservedElem) window.SurplusI18n.number(reservedElem,reservedCount);
}

/* ==========================================================================
   5. Flash Alerts Dismissal
   ========================================================================== */
function initFlashDismiss() {
  const flashAlerts = document.querySelectorAll('.flash-alert');
  flashAlerts.forEach(alert => {
    if (!(alert instanceof HTMLElement)) return;
    const dismissBtn = alert.querySelector('.flash-dismiss-btn');
    if (dismissBtn) {
      dismissBtn.addEventListener('click', () => {
        alert.style.opacity = '0';
        alert.style.transform = 'translateY(-10px)';
        setTimeout(() => alert.remove(), 250);
      });
    }

    if (alert.classList.contains('flash-ok')) {
      setTimeout(() => {
        if (document.body.contains(alert)) {
          alert.style.transition = 'opacity 0.4s ease, transform 0.4s ease';
          alert.style.opacity = '0';
          alert.style.transform = 'translateY(-10px)';
          setTimeout(() => alert.remove(), 400);
        }
      }, 7000);
    }
  });
}

/* ==========================================================================
   6. Smooth Anchor Navigation
   ========================================================================== */
function initSmoothScroll() {
  document.querySelectorAll('a[href^="#"]').forEach(anchor => {
    anchor.addEventListener('click', function(e) {
      const targetId = this.getAttribute('href');
      if (targetId === '#' || !targetId.startsWith('#')) return;

      const targetElement = document.querySelector(targetId);
      if (targetElement) {
        e.preventDefault();
        targetElement.scrollIntoView({
          behavior: 'smooth',
          block: 'start'
        });
        targetElement.setAttribute('tabindex', '-1');
        targetElement.focus({ preventScroll: true });
      }
    });
  });
}

function initNotificationClient() {
  const bellBtn = document.getElementById('notif-bell-btn');
  const notifWrapper = document.getElementById('notif-wrapper');
  const notifPanel = document.getElementById('notif-panel');
  const notifBadge = document.getElementById('notif-badge');
  const notifList = document.getElementById('notif-list');
  const markReadBtn = document.getElementById('notif-mark-read-btn');

  if (!bellBtn || !notifPanel) return;

  // Toggle notification panel
  bellBtn.addEventListener('click', (e) => {
    e.stopPropagation();
    const isOpen = notifPanel.classList.contains('open');
    if (isOpen) {
      notifPanel.classList.remove('open');
      bellBtn.setAttribute('aria-expanded', 'false');
    } else {
      notifPanel.classList.add('open');
      bellBtn.setAttribute('aria-expanded', 'true');
    }
  });

  // Close when clicking outside
  document.addEventListener('click', (e) => {
    if (!(e.target instanceof Node)) return;
    if (notifWrapper && !notifWrapper.contains(e.target)) {
      notifPanel.classList.remove('open');
      bellBtn.setAttribute('aria-expanded', 'false');
    }
  });

  // Mark all read button
  if (markReadBtn) {
    markReadBtn.addEventListener('click', () => {
      fetch('/api/notifications/mark-read', { method: 'POST', headers: { [document.querySelector('meta[name="_csrf_header"]').getAttribute('content')]: document.querySelector('meta[name="_csrf"]').getAttribute('content') } })
        .then(response => { if (!response.ok || response.redirected) throw new Error('Request unavailable'); return response.json(); })
        .then(() => {
          if (notifBadge) {
            window.SurplusI18n.number(notifBadge,0);
            notifBadge.style.display = 'none';
          }
          if (notifList) {
            notifList.querySelectorAll('.notif-item').forEach(item => {
              item.classList.remove('unread');
            });
          }
        })
        .catch(() => { window.SurplusI18n.text(markReadBtn,'Could not mark as read. Retry'); });
    });
  }

  // Helper to render notification items
  function prependNotification(notif) {
    if (!notifList) return;

    // Remove empty state message if present
    const emptyState = notifList.querySelector('.notif-empty');
    if (emptyState) emptyState.remove();

    // Check if notification already exists by ID
    if (notif.id && notifList.querySelector(`[data-notif-id="${notif.id}"]`)) {
      return;
    }

    const item = document.createElement('div');
    item.className = `notif-item ${notif.read ? '' : 'unread'}`;
    if (notif.id) item.setAttribute('data-notif-id', notif.id);

    let icon = '📢';
    if (notif.type === 'DONATION_ADDED') icon = '🍲';
    else if (notif.type === 'RESERVATION_CONFIRMED') icon = '✅';
    else if (notif.type === 'DEADLINE_ALERT') icon = '⏰';
    else if (notif.type === 'VOLUNTEER_UPDATE') icon = '🚚';

    item.innerHTML = `
      <div class="notif-item-icon"><span>${icon}</span></div>
      <div class="notif-item-body">
        <strong class="notif-item-title">${escapeHtml(notif.title || 'Update')}</strong>
        <p class="notif-item-msg">${escapeHtml(notif.message || '')}</p>
      </div>
    `;

    window.SurplusI18n.system(item.querySelector('.notif-item-title'), notif.title || 'Notice');
    window.SurplusI18n.system(item.querySelector('.notif-item-msg'), notif.message || '');
    notifList.insertBefore(item, notifList.firstChild);

    // Update badge count
    if (!notif.read && notifBadge) {
      const current = parseInt(notifBadge.textContent, 10) || 0;
      window.SurplusI18n.number(notifBadge,current + 1);
      notifBadge.style.display = 'flex';
    }
  }

  function escapeHtml(str) {
    const div = document.createElement('div');
    div.textContent = str;
    return div.innerHTML;
  }

  // REST Polling function
  function pollNotifications() {
    fetch('/api/notifications')
      .then(response => { if (!response.ok || response.redirected) throw new Error('Request unavailable'); return response.json(); })
      .then(list => {
        if (Array.isArray(list)) {
          let unread = 0;
          window.SurplusI18n.release(notifList);
          notifList.replaceChildren();
          list.slice().reverse().forEach(n => {
            if (!n.read) unread++;
            prependNotification(n);
          });
          if (list.length === 0) { const empty = document.createElement('p'); empty.className = 'notif-empty'; window.SurplusI18n.text(empty,'You are up to date.'); notifList.append(empty); }
          if (notifBadge) {
            window.SurplusI18n.number(notifBadge,unread);
            notifBadge.style.display = unread > 0 ? 'flex' : 'none';
          }
        }
      })
      .catch(() => {
        // Silently continue polling
      });
  }

  // Regular polling interval (every 10 seconds)
  setInterval(pollNotifications, 10000);
}

/* ==========================================================================
   9. Partial Food Quantity Selectors (Part 3)
   ========================================================================== */
function initQuantitySelectors() {
  const forms = document.querySelectorAll('.partial-claim-form');

  forms.forEach(form => {
    const minusBtn = /** @type {HTMLButtonElement} */ (form.querySelector('.qty-minus'));
    const plusBtn = /** @type {HTMLButtonElement} */ (form.querySelector('.qty-plus'));
    const input = /** @type {HTMLInputElement} */ (form.querySelector('.qty-numeric-input'));
    const countVal = form.querySelector('.reserve-count-val');

    if (!input) return;

    const maxStock = parseInt(input.getAttribute('data-max') || input.max || '1', 10);
    const minVal = 1;

    function updateUi(val) {
      input.value = val;
      if (countVal) {
        window.SurplusI18n.number(countVal,val);
      }
      if (minusBtn) {
        minusBtn.disabled = (val <= minVal);
      }
      if (plusBtn) {
        plusBtn.disabled = (val >= maxStock);
      }
    }

    if (minusBtn) {
      minusBtn.addEventListener('click', (e) => {
        e.preventDefault();
        let current = parseInt(input.value, 10) || 1;
        if (current > minVal) {
          updateUi(current - 1);
        }
      });
    }

    if (plusBtn) {
      plusBtn.addEventListener('click', (e) => {
        e.preventDefault();
        let current = parseInt(input.value, 10) || 1;
        if (current < maxStock) {
          updateUi(current + 1);
        }
      });
    }

    input.addEventListener('input', () => {
      let raw = input.value.replace(/[^0-9]/g, '');
      if (raw === '') {
        if (countVal) window.SurplusI18n.number(countVal,1);
        return;
      }
      let val = parseInt(raw, 10);
      if (val > maxStock) val = maxStock;
      if (val < minVal) val = minVal;
      updateUi(val);
    });

    input.addEventListener('blur', () => {
      let val = parseInt(input.value, 10);
      if (isNaN(val) || val < minVal) {
        val = minVal;
      } else if (val > maxStock) {
        val = maxStock;
      }
      updateUi(val);
    });

    // Initial state
    let initialVal = parseInt(input.value, 10) || 1;
    updateUi(initialVal);
  });
}
