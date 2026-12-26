import { SECTIONS } from '../utils/navigation'
import ThemeToggle from './ThemeToggle'
import './AppShell.css'

const SECTION_DESCRIPTIONS = {
  overview: 'Daily summary across workouts, body weight, and nutrition.',
  workouts: 'Log completed training sessions and inspect set history.',
  nutrition: 'Record daily calories and macronutrient intake.',
  'body-weight': 'Track morning weigh-ins and body-weight history.',
  progress: 'Inspect strength progression per exercise over time.',
}

function BrandMark() {
  return (
    <span className="app-shell-mark" aria-hidden="true">
      <svg
        width="18"
        height="18"
        viewBox="0 0 24 24"
        fill="none"
        stroke="currentColor"
        strokeWidth="2.2"
        strokeLinecap="round"
        strokeLinejoin="round"
      >
        <path d="M6.5 6.5v11M17.5 6.5v11M3 9.5v5M21 9.5v5M6.5 12h11" />
      </svg>
    </span>
  )
}

function NavIcon({ id }) {
  const shared = {
    width: 16,
    height: 16,
    viewBox: '0 0 24 24',
    fill: 'none',
    stroke: 'currentColor',
    strokeWidth: 2,
    strokeLinecap: 'round',
    strokeLinejoin: 'round',
    'aria-hidden': true,
    className: 'app-nav-icon',
  }

  if (id === 'overview') {
    return (
      <svg {...shared}>
        <rect x="3" y="3" width="7" height="7" rx="1.5" />
        <rect x="14" y="3" width="7" height="7" rx="1.5" />
        <rect x="14" y="14" width="7" height="7" rx="1.5" />
        <rect x="3" y="14" width="7" height="7" rx="1.5" />
      </svg>
    )
  }
  if (id === 'workouts') {
    return (
      <svg {...shared}>
        <path d="M6.5 6.5v11M17.5 6.5v11M3 9.5v5M21 9.5v5M6.5 12h11" />
      </svg>
    )
  }
  if (id === 'nutrition') {
    return (
      <svg {...shared}>
        <path d="M12 3c2.5 2.5 4 5.5 4 8a4 4 0 1 1-8 0c0-2.5 1.5-5.5 4-8z" />
        <path d="M12 14v7" />
      </svg>
    )
  }
  if (id === 'body-weight') {
    return (
      <svg {...shared}>
        <rect x="3" y="3" width="18" height="18" rx="3" />
        <path d="M8 10a4 4 0 0 1 8 0" />
        <path d="m12 10 2-2" />
      </svg>
    )
  }
  return (
    <svg {...shared}>
      <path d="M3 17l6-6 4 4 8-8" />
      <path d="M17 7h4v4" />
    </svg>
  )
}

function AppShell({
  user,
  activeSection,
  onSelectSection,
  onLogout,
  loggingOut,
  logoutError,
  theme,
  onToggleTheme,
  children,
}) {
  const currentSection = SECTIONS.find((section) => section.id === activeSection) ?? SECTIONS[0]
  const currentDescription = SECTION_DESCRIPTIONS[currentSection.id] ?? ''

  const handleLinkClick = (sectionId) => (event) => {
    if (
      event.defaultPrevented ||
      event.button !== 0 ||
      event.metaKey ||
      event.altKey ||
      event.ctrlKey ||
      event.shiftKey
    ) {
      return
    }
    event.preventDefault()
    onSelectSection(sectionId)
  }

  return (
    <div className="app-shell">
      <div className="app-shell-frame">
        <div className="app-shell-sidebar">
          <div className="app-shell-brand">
            <BrandMark />
            <div className="app-shell-brand-copy">
              <h1 className="app-shell-title">Gym Progress Tracker</h1>
              <p className="app-shell-subtitle">Training &amp; Nutrition Log</p>
            </div>
          </div>

          <nav className="app-nav" aria-label="Primary">
            {SECTIONS.map((section) => {
              const isActive = section.id === currentSection.id
              return (
                <a
                  key={section.id}
                  href={section.hash}
                  className={`app-nav-link${isActive ? ' is-active' : ''}`}
                  aria-current={isActive ? 'page' : undefined}
                  data-section={section.id}
                  onClick={handleLinkClick(section.id)}
                >
                  <NavIcon id={section.id} />
                  <span>{section.label}</span>
                </a>
              )
            })}
          </nav>
        </div>

        <div className="app-shell-workspace">
          <header className="app-shell-topbar">
            <div className="app-shell-heading">
              <h2 className="app-shell-section-title">{currentSection.label}</h2>
              {currentDescription ? (
                <p className="app-shell-section-subtitle">{currentDescription}</p>
              ) : null}
            </div>

            <div className="app-shell-account">
              <ThemeToggle mode={theme} onToggle={onToggleTheme} />
              {user ? (
                <>
                  <span className="header-account">
                    Signed in as <strong>{user.username}</strong>
                  </span>
                  <button
                    type="button"
                    className="logout-button"
                    onClick={onLogout}
                    disabled={loggingOut}
                  >
                    {loggingOut ? 'Logging out...' : 'Log out'}
                  </button>
                </>
              ) : null}
            </div>
          </header>

          {logoutError ? (
            <p className="header-error" role="alert">
              {logoutError}
            </p>
          ) : null}

          <main className="app-shell-main">{children}</main>
        </div>
      </div>
    </div>
  )
}

export default AppShell
