package life.qbic.datamanager.views.landing;

import org.springframework.stereotype.Component;

/**
 * <b> Handles the view elements of the {@link LandingPageLayout}. </b>
 * <p>
 * This class no longer wires click listeners on the sign-in and registration controls, and that is
 * the fix rather than an omission. They used to be {@code Button}s calling
 * {@code UI.getCurrent().navigate(AppRoutes.LOGIN)} / {@code navigate(AppRoutes.REGISTER)}. That
 * built the URL from a literal, so it ignored {@code server.servlet.context-path}
 * ({@code DM_SERVICE_CONTEXT_PATH}): an instance served under a context prefix sent the reader to
 * {@code /login} at the host root -- a 404, or whatever else answers there. The string was valid
 * and the page rendered, so no build could catch it.
 * <p>
 * Those controls are now {@code RouterLink}s built from the route classes ({@code LoginLayout},
 * {@code UserRegistrationMain}). The framework resolves the href, so the context path is applied
 * once, by Vaadin, instead of being repeated by hand at every call site -- and the element is a
 * real anchor that can be middle-clicked or opened in a new tab.
 * <p>
 * The interface is kept because the layout still registers itself through it, which is what marks
 * the layout instance as the one currently on screen. Removing the indirection would be a wider
 * change than this fix warrants.
 *
 * @since 1.0.0
 */
@Component
public class LandingPageHandler implements LandingPageHandlerInterface {

  private LandingPageLayout registeredLandingPage;

  @Override
  public void handle(LandingPageLayout layout) {
    if (registeredLandingPage != layout) {
      this.registeredLandingPage = layout;
    }
  }
}
