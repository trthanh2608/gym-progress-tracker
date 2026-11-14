function Header({ user, onLogout, loggingOut = false, logoutError }) {
  return (
    <header className="header">
      <h1>Gym Progress Tracker</h1>
      <p className="subtitle">Track your workouts, nutrition, and body weight.</p>
      {user && (
        <div className="header-account">
          <p>Signed in as <strong>{user.username}</strong></p>
          <button type="button" className="logout-button" onClick={onLogout} disabled={loggingOut}>
            {loggingOut ? 'Logging out…' : 'Log out'}
          </button>
        </div>
      )}
      {logoutError && <p className="error-message header-error" role="alert">{logoutError}</p>}
    </header>
  )
}

export default Header
