import { SECTIONS } from '../utils/navigation'
import './AppShell.css'

const SECTION_DESCRIPTIONS = {
  overview: 'Daily summary across workouts, body weight, and nutrition.',
  workouts: 'Log completed training sessions and inspect set history.',
  nutrition: 'Record daily calories and macronutrient intake.',
  'body-weight': 'Track morning weigh-ins and body-weight history.',
  progress: 'Inspect strength progression per exercise over time.',
}

function AppShell({
  user,
  activeSection,
  onSelectSection,
  onLogout,
  loggingOut,
  logoutError,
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
            <h1 className="app-shell-title">Gym Progress Tracker</h1>
            <p className="app-shell-subtitle">Training &amp; Nutrition Log</p>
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
                  {section.label}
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

            {user ? (
              <div className="app-shell-account">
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
              </div>
            ) : null}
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
