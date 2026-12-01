package life.qbic.datamanager.views;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.router.BeforeEnterEvent;
import com.vaadin.flow.router.BeforeEnterObserver;
import com.vaadin.flow.router.Route;
import jakarta.annotation.security.PermitAll;
import life.qbic.datamanager.views.AppRoutes.ProjectRoutes;

/**
 * <b>Post-login entry point</b>
 * <p>
 * Represents the "root" route for a signed-in user: it has no semantic information and forwards to
 * the default entry page, the project overview.
 * <p>
 * The empty route itself is owned by
 * {@link life.qbic.datamanager.views.landing.LandingPage} (spike): a visitor who is not signed in
 * sees the product landing page there, and is redirected here only after logging in. The landing
 * page forwards to the project overview directly, so this class is reached from the login flow and
 * from links that address it explicitly.
 *
 * @since 1.0.0
 */
@Route(value = "home", layout = UserMainLayout.class)
@PermitAll
public class MainPage extends Div implements BeforeEnterObserver {

  @Override
  public void beforeEnter(BeforeEnterEvent event) {
    event.forwardTo(ProjectRoutes.PROJECTS);
  }
}
