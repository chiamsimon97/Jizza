import { Routes, Route, Navigate } from 'react-router-dom'
import { isSettingsPath } from '@/components/layout/navigation'
import { SettingsDialogProvider, useSettingsBackdrop, useSettingsDialog } from '@/pages/settings/settingsDialog'
import { AppShell } from '@/components/layout/AppShell'
import { EnrollmentRoute, ProtectedRoute } from '@/components/layout/ProtectedRoute'
import { LoginPage } from '@/pages/LoginPage'
import { RegisterPage } from '@/pages/RegisterPage'
import { MfaPage } from '@/pages/MfaPage'
import { RecoverPage } from '@/pages/RecoverPage'
import { VerifyEmailPage } from '@/pages/VerifyEmailPage'
import { SmartSignInApprovePage } from '@/pages/SmartSignInApprovePage'
import { ChatPage } from '@/pages/ChatPage'
import { NotificationsPage } from '@/pages/NotificationsPage'
import { CosmosView } from '@/pages/memory/CosmosView'
import { AgentsPage } from '@/pages/AgentsPage'
import { NewAgentPage } from '@/pages/agents/NewAgentPage'
import { AgentDetailPage } from '@/pages/agents/AgentDetailPage'
import { OrganizationAgentTemplatesPage } from '@/pages/OrganizationAgentTemplatesPage'
import { OrganizationRecipeTemplatesPage } from '@/pages/OrganizationRecipeTemplatesPage'
import { TasksPage } from '@/pages/TasksPage'
import { ConnectorsPage } from '@/pages/connectors/ConnectorsPage'
import { ChannelsPage } from '@/pages/settings/ChannelsPage'
import { ServiceEditorPage } from '@/pages/connectors/ServiceEditorPage'
import { McpServerPage } from '@/pages/connectors/McpServers'
import { FunctionsPage } from '@/pages/FunctionsPage'
import { FormsPage } from '@/pages/FormsPage'
import { FormBuilderPage } from '@/pages/FormBuilderPage'
import { PublicFormPage } from '@/pages/PublicFormPage'
import { AnswerLinkPage } from '@/pages/AnswerLinkPage'
import { HealthCheckPage } from '@/pages/HealthCheckPage'
import { RecordingsPage } from '@/pages/RecordingsPage'
import { RecordWithJizzaPage } from '@/pages/RecordWithJizzaPage'
import { HelpPage } from '@/pages/HelpPage'
import { WorkflowsPage } from '@/pages/WorkflowsPage'
import { ProceduresPage } from '@/pages/ProceduresPage'
import { GuardrailsPage } from '@/pages/GuardrailsPage'
import { OrganizationGuardrailsPage } from '@/pages/OrganizationGuardrailsPage'
import { ActivityPage } from '@/pages/ActivityPage'
import { UsagePage } from '@/pages/UsagePage'
import { RunHistoryPage } from '@/pages/RunHistoryPage'
import { SecurityPage } from '@/pages/SecurityPage'
import { AiModelsPage } from '@/pages/AiModelsPage'
import { DevicesPage } from '@/pages/DevicesPage'
import { AppReachPage } from '@/pages/settings/AppReachPage'
import { AddWorkPage } from '@/pages/AddWorkPage'
import { SetupTwoStepPage } from '@/pages/SetupTwoStepPage'
import { MembersPage } from '@/pages/MembersPage'
import { MyMedicinesPage } from '@/pages/MyMedicinesPage'
import { InvitationsPage } from '@/pages/InvitationsPage'
import { PublicListingPage } from '@/pages/PublicListingPage'
import { ListingReviewsPage } from '@/pages/ListingReviewsPage'
import { RegisteredAccountsPage } from '@/pages/RegisteredAccountsPage'
import { DiscoverPage, DiscoverProfilePage } from '@/pages/DiscoverPage'
import { RequirePermission } from '@/auth/RequirePermission'
import { PersonalOnly } from '@/auth/PersonalOnly'
import { PERMISSIONS } from '@/lib/permissions'
import { HubLayout } from '@/components/layout/HubLayout'
import { SettingsLayout } from '@/pages/settings/SettingsLayout'
import { GeneralSettingsPage } from '@/pages/settings/GeneralSettingsPage'
import { GetReadyPage } from '@/components/onboarding/GetReady'
import { HealthPage, MoneyPage, WorkPage } from '@/pages/AreaPages'
import { PagesHome } from '@/modules/pages/PagesHome'
import { ModulePage } from '@/modules/pages/ModulePage'
import { BuilderPage } from '@/modules/builder/BuilderPage'
import { FamilyHomePage } from '@/pages/FamilyHomePage'
import { HomePage } from '@/pages/HomePage'
import { BlueprintsGate } from '@/organization/BlueprintsGate'
import { OrgChart } from '@/organization/screens/OrgChart'
import { Positions } from '@/organization/screens/Positions'
import { LentApps } from '@/organization/screens/LentApps'
import { RequireOrgPermission } from '@/organization/RequireOrgPermission'
import { BlueprintsSettings } from '@/organization/screens/BlueprintsSettings'
import { WhoseMemory } from '@/organization/screens/WhoseMemory'
import { Blueprints } from '@/organization/screens/Blueprints'
import { Templates } from '@/organization/screens/Templates'
import { Designer } from '@/organization/screens/Designer'
import { Jobs } from '@/organization/screens/Jobs'
import { JobPage } from '@/organization/screens/JobPage'
import { PostJob } from '@/organization/screens/PostJob'

export default function App() {
  const { routesLocation, state } = useSettingsBackdrop()
  return (
    <SettingsDialogProvider value={state}>
      <Routes location={routesLocation}>
        {/* Public */}
        <Route path="/login" element={<LoginPage />} />
        <Route path="/register" element={<RegisterPage />} />
        <Route path="/mfa" element={<MfaPage />} />
        <Route path="/recover" element={<RecoverPage />} />
        <Route path="/verify-email" element={<VerifyEmailPage />} />
        {/* Opened by a phone that scanned the login page's QR; it checks the sign-in itself. */}
        <Route path="/smart-sign-in" element={<SmartSignInApprovePage />} />
        {/* A published form's link: anyone can fill it in, signed in or not. */}
        <Route path="/f/:token" element={<PublicFormPage />} />
        <Route path="/answer/:id" element={<AnswerLinkPage />} />

        <Route element={<EnrollmentRoute />}>
          <Route path="/setup-2fa" element={<SetupTwoStepPage />} />
        </Route>

        {/* Protected */}
        <Route element={<ProtectedRoute />}>
          <Route element={<ShellWithSettings />}>
            {/* The Individual account's own modules; an Organization account goes to its home. Similar
                pages share one menu entry (HubLayout shows their tabs); each keeps its own address. */}
            <Route element={<PersonalOnly />}>
              <Route path="/chat" element={<ChatPage />} />
              <Route path="/my-medicines" element={<MyMedicinesPage />} />
            {/* "Get Jizza ready": the first-run checklist, linked from the empty chat. */}
            <Route path="/welcome" element={<GetReadyPage />} />
            <Route path="/add-work" element={<AddWorkPage />} />
            {/* Vita's Health and Kai's Money, in the menu; /agents/<id>?tab=health|portfolio redirect here. */}
            <Route path="/health" element={<HealthPage />} />
            <Route path="/money" element={<MoneyPage />} />
            {/* Cato's Work record (career), while the professional switch is on. /work is the Blueprints work panel. */}
            <Route path="/career" element={<WorkPage />} />
              {/* Conversations live in the chat workspace's left column now. */}
              <Route path="/conversations" element={<Navigate to="/chat" replace />} />
                <Route path="/build" element={<Navigate to="/workflows" replace />} />
              <Route element={<HubLayout hub="build" />}>
              <Route path="/tasks/:tab?" element={<TasksPage />} />
                <Route path="/workflows" element={<WorkflowsPage />} />
                <Route path="/recordings" element={<RecordingsPage />} />
                <Route path="/recordings/jizza/:id" element={<RecordWithJizzaPage />} />
                <Route path="/forms" element={<FormsPage />} />
                <Route path="/functions/:functionId?" element={<FunctionsPage />} />
                <Route path="/procedures" element={<ProceduresPage />} />
              </Route>
              <Route path="/forms/:formId" element={<FormBuilderPage />} />
              <Route path="/autonomy" element={<Navigate to="/guardrails" replace />} />
              {/* Activity, Run history and Usage switch with their own strip (MonitorTabs). */}
              <Route path="/activity" element={<ActivityPage />} />
              <Route path="/activity/health" element={<HealthCheckPage />} />
              <Route path="/runs" element={<RunHistoryPage />} />
              <Route path="/usage" element={<UsagePage />} />
            </Route>
            {/* Your own agents, memory and pages: reachable from an Organization too ("My agents" in its menu). */}
            <Route element={<HubLayout hub="agents" />}>
              <Route path="/agents" element={<AgentsPage />} />
              <Route path="/memory" element={<CosmosView />} />
              <Route path="/memory/accounts" element={<WhoseMemory />} />
              <Route path="/memory/:agentId" element={<CosmosView />} />
              {/* Module Builder (M4): the person's own pages inside their agents' areas. */}
              <Route path="/pages" element={<PagesHome />} />
            </Route>
            <Route path="/pages/:moduleId/:slug/edit" element={<BuilderPage />} />
            <Route path="/pages/:moduleId/:slug?" element={<ModulePage />} />
            <Route path="/agents/new" element={<NewAgentPage />} />
            <Route path="/agents/:agentId" element={<AgentDetailPage />} />

            {/* A Family account's home; other accounts are sent to their own. */}
          <Route path="/family" element={<FamilyHomePage />} />
          {/* Home (Blueprint 8.2 / 8.12): the landing page of the Individual and Organization accounts. */}
          <Route path="/home" element={<HomePage />} />
          <Route path="/notifications" element={<NotificationsPage />} />
          <Route path="/inbox" element={<Navigate to="/notifications" replace />} />
            <Route path="/help/:slug?" element={<HelpPage />} />
            <Route path="/invitations" element={<InvitationsPage />} />
            <Route path="/discover" element={<DiscoverPage />} />
            <Route path="/discover/:orgId" element={<DiscoverProfilePage />} />
            <Route element={<HubLayout hub="platform" />}>
              <Route path="/admin/listings" element={<ListingReviewsPage />} />
              <Route path="/admin/accounts" element={<RegisteredAccountsPage />} />
            </Route>
            <Route element={<HubLayout hub="organization" />}>
              <Route element={<RequirePermission permission={PERMISSIONS.LISTING_MANAGE} />}>
                <Route path="/organization/listing" element={<PublicListingPage />} />
              </Route>
              <Route element={<RequirePermission permission={PERMISSIONS.MEMBERS_VIEW} />}>
                <Route path="/members" element={<MembersPage />} />
              </Route>
              <Route element={<RequirePermission permission={PERMISSIONS.AGENT_TEMPLATE_MANAGE} />}>
                <Route path="/organization/agent-templates" element={<OrganizationAgentTemplatesPage />} />
                <Route path="/organization/recipe-templates" element={<OrganizationRecipeTemplatesPage />} />
              </Route>
            </Route>
            {/* Organization Blueprints: Work. Jobs are open to every member; what they see and do comes from OrgAccess. */}
            <Route element={<BlueprintsGate />}>
              <Route element={<HubLayout hub="work" />}>
                <Route path="/work" element={<Navigate to="/work/panel" replace />} />
                <Route path="/work/panel" element={<Jobs panel />} />
                <Route path="/work/jobs" element={<Jobs />} />
                <Route path="/work/jobs/:id" element={<JobPage />} />
                <Route path="/work/post" element={<PostJob />} />
              </Route>
            </Route>
            {/* Organization Blueprints: People. Not there while the switch is off or the account has not turned it on. */}
            <Route element={<BlueprintsGate />}>
              <Route element={<HubLayout hub="people" />}>
                <Route element={<RequireOrgPermission permission={PERMISSIONS.ORG_TREE_VIEW} what="see the org chart" />}>
                  <Route path="/people/chart" element={<OrgChart />} />
                </Route>
                <Route element={<RequireOrgPermission permission={PERMISSIONS.ORG_TREE_VIEW} what="see positions and access" />}>
                  <Route path="/people/access" element={<Positions />} />
                </Route>
                <Route path="/people/apps" element={<LentApps />} />
              </Route>
            </Route>
            {/* Organization Blueprints: the blueprints and their designer. */}
            <Route element={<BlueprintsGate />}>
              {/* The list and the starter packs show the Blueprints tabs, like Work and People; the designer keeps the full page. */}
              <Route element={<HubLayout hub="work" />}>
                <Route element={<RequireOrgPermission permission={PERMISSIONS.BLUEPRINT_VIEW} what="see blueprints" />}>
                  <Route path="/blueprints" element={<Blueprints />} />
                </Route>
                <Route element={<RequireOrgPermission permission={PERMISSIONS.ORG_TEMPLATES_INSTALL} what="install templates" />}>
                  <Route path="/blueprints/templates" element={<Templates />} />
                </Route>
              </Route>
              <Route element={<RequireOrgPermission permission={PERMISSIONS.BLUEPRINT_VIEW} what="see blueprints" />}>
                <Route path="/blueprints/:id" element={<Designer />} />
              </Route>
            </Route>
            <Route path="/connections" element={<Navigate to="/connectors" replace />} />

            {/* Settings opens as a dialog over the page behind (SettingsOverlay); here its addresses
                show no page of their own. */}
            <Route path="/settings/*" element={null} />
            <Route path="/connectors" element={null} />
            <Route path="/connectors/*" element={null} />
            <Route path="/guardrails" element={null} />
            <Route path="/organization/guardrails" element={null} />
          </Route>
        </Route>

        <Route path="*" element={<Navigate to="/home" replace />} />
      </Routes>
    </SettingsDialogProvider>
  )
}

/** The app's frame, with the Settings dialog over the page while the address is a Settings section. */
function ShellWithSettings() {
  return (
    <>
      <AppShell />
      <SettingsOverlay />
    </>
  )
}

/** Settings' sections, at the real address, inside the dialog. */
function SettingsOverlay() {
  const { location } = useSettingsDialog()
  if (!isSettingsPath(location.pathname)) return null
  return (
    <Routes location={location}>
      <Route element={<SettingsLayout />}>
        <Route path="/settings/general" element={<GeneralSettingsPage />} />
        <Route path="/settings/security" element={<SecurityPage />} />
        <Route path="/settings/ai-models" element={<AiModelsPage />} />
        <Route path="/settings/channels" element={<ChannelsPage />} />
        <Route element={<PersonalOnly />}>
          <Route path="/settings/apps" element={<AppReachPage />} />
        </Route>
        <Route element={<RequirePermission permission={PERMISSIONS.DEVICE_VIEW} />}>
          <Route path="/settings/devices" element={<DevicesPage />} />
        </Route>
        <Route element={<RequirePermission permission={PERMISSIONS.CONNECTOR_VIEW} />}>
          <Route path="/connectors" element={<ConnectorsPage />} />
          {/* An app's editor stays inside Settings, with the section list and the way back. */}
          <Route path="/connectors/mcp/:mcpId" element={<McpServerPage />} />
          <Route path="/connectors/:serviceId/:tab?" element={<ServiceEditorPage />} />
        </Route>
        <Route element={<PersonalOnly />}>
          <Route path="/guardrails" element={<GuardrailsPage />} />
        </Route>
        <Route element={<RequirePermission permission={PERMISSIONS.GUARDRAILS_VIEW} />}>
          <Route path="/organization/guardrails" element={<OrganizationGuardrailsPage />} />
        </Route>
        <Route element={<RequirePermission permission={PERMISSIONS.ORG_SETTINGS_MANAGE} />}>
          <Route path="/settings/blueprints" element={<BlueprintsSettings />} />
          <Route path="/settings/whose-memory" element={<WhoseMemory />} />
        </Route>
      </Route>
      <Route path="/settings" element={<Navigate to="/settings/general" replace />} />
      <Route path="/settings/*" element={<Navigate to="/settings/general" replace />} />
    </Routes>
  )
}
