(() => {
  const isZh = document.documentElement.lang.toLowerCase().startsWith("zh");

  // 1. Theme Toggle (Nothing Black <-> Classic Paper White)
  const themeBtn = document.getElementById("themeToggle");
  const themeLabel = document.getElementById("themeLabel");
  const savedTheme = localStorage.getItem("freespeak-theme") || "dark";

  function applyTheme(theme) {
    document.documentElement.setAttribute("data-theme", theme);
    localStorage.setItem("freespeak-theme", theme);
    if (themeLabel) {
      themeLabel.textContent = isZh
        ? theme === "dark" ? "暗黑" : "纯白"
        : theme === "dark" ? "DARK" : "LIGHT";
    }
  }
  applyTheme(savedTheme);

  if (themeBtn) {
    themeBtn.addEventListener("click", () => {
      const next = document.documentElement.getAttribute("data-theme") === "light" ? "dark" : "light";
      applyTheme(next);
    });
  }

  // 2. Mobile Navigation Drawer
  const menuBtn = document.getElementById("mobileMenuBtn");
  const menuDrawer = document.getElementById("mobileNavDrawer");

  function setMenuOpen(open) {
    if (!menuBtn || !menuDrawer) return;
    menuDrawer.classList.toggle("is-open", open);
    menuBtn.setAttribute("aria-expanded", String(open));
    menuBtn.textContent = open ? "✕" : "≡";
  }

  if (menuBtn && menuDrawer) {
    menuBtn.addEventListener("click", () => {
      const isOpen = menuDrawer.classList.contains("is-open");
      setMenuOpen(!isOpen);
    });

    menuDrawer.querySelectorAll("a").forEach((link) => {
      link.addEventListener("click", () => setMenuOpen(false));
    });

    window.addEventListener("resize", () => {
      if (window.innerWidth > 720) setMenuOpen(false);
    });
  }

  // 3. Model Catalog Filter
  const filterBtns = document.querySelectorAll("[data-filter]");
  const modelCards = document.querySelectorAll("[data-categories]");

  filterBtns.forEach((btn) => {
    btn.addEventListener("click", () => {
      const cat = btn.getAttribute("data-filter");
      filterBtns.forEach((b) => b.classList.toggle("active", b === btn));
      modelCards.forEach((card) => {
        const cats = (card.getAttribute("data-categories") || "").split(" ");
        card.hidden = cat !== "all" && !cats.includes(cat);
      });
    });
  });

  // 4. Copy Build Commands
  const copyBtn = document.getElementById("copyBuildCmd");
  const buildCode = document.getElementById("buildCmdText");

  if (copyBtn && buildCode) {
    copyBtn.addEventListener("click", async () => {
      const raw = buildCode.innerText.trim();
      try {
        await navigator.clipboard.writeText(raw);
        const prev = copyBtn.textContent;
        copyBtn.textContent = isZh ? "已复制" : "COPIED";
        setTimeout(() => {
          copyBtn.textContent = prev;
        }, 1600);
      } catch {
        // Fallback no-op
      }
    });
  }
})();
