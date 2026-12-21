import { lazy, Suspense } from 'react'
import { Route, Routes } from 'react-router-dom'
import { Loading } from '../components/ui.jsx'
import MainLayout from '../layouts/MainLayout.jsx'
import HomePage from '../pages/HomePage.jsx'
import NotFoundPage from '../pages/NotFoundPage.jsx'
import { RequireAdmin, RequireAuth } from './guards.jsx'
const LiveMatchesPage = lazy(() => import('../pages/LiveMatchesPage.jsx'))
const MatchCentreLayout = lazy(() => import('../pages/MatchCentreLayout.jsx'))
const MatchDetailsPage = lazy(() => import('../pages/MatchDetailsPage.jsx'))
const LiveScoreboardPage = lazy(() => import('../pages/LiveScoreboardPage.jsx'))
const ScorecardPage = lazy(() => import('../pages/ScorecardPage.jsx'))
const CommentaryPage = lazy(() => import('../pages/CommentaryPage.jsx'))
const PredictionsPage = lazy(() => import('../pages/PredictionsPage.jsx'))
const LeaderboardPage = lazy(() => import('../pages/LeaderboardPage.jsx'))
const AskMatchPage = lazy(() => import('../pages/AskMatchPage.jsx'))
const FanChatPage = lazy(() => import('../pages/FanChatPage.jsx'))
const MatchAnalyticsPage = lazy(() => import('../pages/MatchAnalyticsPage.jsx'))
const PlayersPage = lazy(() => import('../pages/PlayersPage.jsx'))
const PlayerStatsPage = lazy(() => import('../pages/PlayerStatsPage.jsx'))
const ProfilePage = lazy(() => import('../pages/ProfilePage.jsx'))
const LoginPage = lazy(() => import('../pages/LoginPage.jsx'))
const SignupPage = lazy(() => import('../pages/SignupPage.jsx'))
const AdminDashboardPage = lazy(() => import('../pages/AdminDashboardPage.jsx'))
const SimulatorAdminPage = lazy(() => import('../pages/SimulatorAdminPage.jsx'))

export default function AppRoutes() {
  return (
    <Suspense fallback={<Loading />}>
    <Routes>
      <Route element={<MainLayout />}>
        <Route index element={<HomePage />} />
        <Route path="matches" element={<LiveMatchesPage />} />
        <Route path="matches/:matchId" element={<MatchCentreLayout />}>
          <Route index element={<MatchDetailsPage />} />
          <Route path="live" element={<LiveScoreboardPage />} />
          <Route path="scorecard" element={<ScorecardPage />} />
          <Route path="commentary" element={<CommentaryPage />} />
          <Route path="analytics" element={<MatchAnalyticsPage />} />
          <Route path="predictions" element={<PredictionsPage />} />
          <Route path="ask" element={<AskMatchPage />} />
          <Route path="chat" element={<FanChatPage />} />
        </Route>
        <Route path="leaderboard" element={<LeaderboardPage />} />
        <Route path="players" element={<PlayersPage />} />
        <Route path="players/:playerId" element={<PlayerStatsPage />} />
        <Route path="profile" element={<RequireAuth><ProfilePage /></RequireAuth>} />
        <Route path="login" element={<LoginPage />} />
        <Route path="signup" element={<SignupPage />} />
        <Route path="admin" element={<RequireAdmin><AdminDashboardPage /></RequireAdmin>} />
        <Route path="admin/simulator" element={<RequireAdmin><SimulatorAdminPage /></RequireAdmin>} />
        <Route path="*" element={<NotFoundPage />} />
      </Route>
    </Routes>
    </Suspense>
  )
}
