package life.qbic.datamanager.views;

/**
 * Defines the data manager's public application routes, that shall be visible by all components
 * within the app.
 * <p>
 * Local routes of components should be listed here with care!
 *
 * @since 1.0.0
 */
public class AppRoutes {

  private AppRoutes() {}

  /**
   * The public product landing page: what the Data Manager is, and what shipped recently. Served to
   * anonymous visitors only; a signed-in user is rerouted to the project overview.
   */
  public static final String LANDING = "";

  /**
   * The news list: every published product announcement, newest first.
   */
  public static final String NEWS = "news";

  /**
   * The name of the route parameter carrying a news entry's slug.
   */
  public static final String NEWS_SLUG_PARAMETER = "slug";

  /**
   * A single news entry, addressed by its feed slug: {@code news/<slug>}.
   */
  public static final String NEWS_POST = "news/:" + NEWS_SLUG_PARAMETER;

  /**
   * The login page that displays the credential fields to authenticate a user in the data manager
   * app.
   */
  public static final String LOGIN = "login";

  /**
   * The route to set a new password after reset
   */
  public static final String NEW_PASSWORD = "registration/new-password";

  /**
   * The route to enable users to reset their password
   */
  public static final String RESET_PASSWORD = "registration/reset-password";

  /**
   * The route to enable new users to create a new account
   */
  public static final String REGISTER = "registration";

  /**
   * The route to enable new users to create a new account with their orcId
   */
  public static final String REGISTER_OIDC = "register/oidc";

  /**
   * The route to inform user to confirm their email after account registration
   */
  public static final String EMAIL_CONFIRMATION = "register/pending-email-confirmation";

  /**
   * Consumes a single-use email confirmation token (AUTH-R-05). Replaces the old
   * {@code /login?confirm-email={userId}} route, which mutated state on retrieval.
   */
  public static final String CONFIRM_EMAIL = "registration/confirm";

  public static class ProjectRoutes {

    private ProjectRoutes() {}

    /**
     * The "Main" page of the data manager app. Location, where you want the user to be directed to,
     * if no explicit path has been provided. Shows all the projects a user has access to.
     */
    public static final String PROJECTS = "projects/list";

    /**
     * Path to the page that shows a selected project's information
     */
    public static final String PROJECT_INFO = "projects/%s/info";

    /**
     * Path to create a new experiment within an existing project
     */
    public static final String EXPERIMENT_CREATION = "projects/%s/experiments/create";

    /**
     * Path to list existing project experiments
     */
    public static final String EXPERIMENTS = "projects/%s/experiments";

    /**
     * Path to investigate a specific experiment in a project
     */
    public static final String EXPERIMENT = "projects/%s/experiments/%s";

    /**
     * Path to list registered project samples
     */
    public static final String SAMPLES = "projects/%s/experiments/%s/samples";

    /**
     * Path to investigate a specific sample's properties within a project
     */
    public static final String SAMPLE = "projects/%s/samples/%s";

    /**
     * Path to list all measurements within a project
     */
    public static final String MEASUREMENTS = "projects/%s/experiments/%s/measurements";

    /**
     * Path to investigate a specific measurement of a project
     */
    public static final String MEASUREMENT = "projects/%s/measurements/%s";

    /**
     * Path to list the raw data generated within the experiment of a project
     */
    public static final String RAWDATA = "projects/%s/experiments/%s/rawdata";

    /**
     * Path to investigate the properties of an analysis
     */
    public static final String ANALYSIS = "projects/%s/analyses/%s";

    /**
     * Path to list all attachments within a projects
     */
    public static final String ATTACHMENT = "projects/%s/attachments";

    public static final String ACCESS = "projects/%s/access";

    public static final String ONTOLOGY = "projects/%s/ontology";

    /**
     * Path to the associated datasets view within a project (FEAT-DATSET-01).
     */
    public static final String DATASETS = "projects/%s/datasets";

    /**
     * The settings page that displays information for the currently logged-in user
     */
    public static final String PROFILE = "settings/profile";

    /**
     * Settings section to manage personal access tokens
     */
    public static final String SETTINGS_API_TOKENS = "settings/api-tokens";

    /**
     * Settings section to manage credentials for external data source instances
     */
    public static final String SETTINGS_EXTERNAL_PROVIDERS = "settings/external-providers";
  }

  public static class GroupsRoutes {

    private GroupsRoutes() {}

    /**
     * Path to the top-level Groups area listing the groups a user belongs to.
     */
    public static final String MY_GROUPS = "groups";

    /**
     * Path to the page to create a new ad-hoc group.
     */
    public static final String NEW_GROUP = "groups/new";

    /**
     * Path to the admin-only page to create a new organisational group (FEAT-USER-GROUPS-01).
     */
    public static final String ADMIN_GROUPS = "groups/admin";

    /**
     * Path to the admin-only page to create a new organisational group (FEAT-USER-GROUPS-01).
     */
    public static final String NEW_ORG_GROUP = "groups/admin/new";

    /**
     * Path to the admin-only page to manage the managers of one organisational group
     * (FEAT-USER-GROUPS-02). The {@code groupId} route parameter identifies the org group.
     */
    public static final String ADMIN_GROUP_MANAGERS = "groups/admin/:groupId/managers";

    /**
     * Path to the page showing one group's details and management surface.
     */
    public static final String GROUP_DETAIL = "groups/:groupId";

    /**
     * Path to the admin-only profile-picture audit trail (set/replace events, force-remove).
     */
    public static final String ADMIN_PROFILE_PICTURES = "groups/admin/profile-pictures";
  }
}