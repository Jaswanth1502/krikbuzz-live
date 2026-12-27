import { Link, useLocation } from 'react-router-dom'

/** Link to the log-in page that brings the fan back to the page they were on. */
export default function LoginLink({ children = 'Log in', className = 'text-accent-text underline' }) {
  const { pathname, search } = useLocation()
  return <Link to="/login" state={{ from: pathname + search }} className={className}>{children}</Link>
}
