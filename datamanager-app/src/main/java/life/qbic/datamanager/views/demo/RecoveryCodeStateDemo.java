package life.qbic.datamanager.views.demo;

import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.H2;
import com.vaadin.flow.component.html.H3;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.orderedlayout.VerticalLayout;
import com.vaadin.flow.router.PageTitle;
import com.vaadin.flow.router.Route;
import com.vaadin.flow.server.auth.AnonymousAllowed;
import com.vaadin.flow.spring.annotation.UIScope;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import life.qbic.datamanager.views.account.RecoveryCodeCountNotice;
import life.qbic.datamanager.views.account.TwoFactorAuthenticationComponent;
import life.qbic.datamanager.views.landing.LandingPageLayout;
import life.qbic.identity.domain.model.mfa.MfaPolicyMode;
import life.qbic.identity.domain.model.mfa.ProtectedSecret;
import life.qbic.identity.domain.model.mfa.SecondFactor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * <b>State gallery for the recovery-code section</b>
 *
 * <p>A development-only page for comparing the recovery-code card at every meaningful count: a
 * full set, a partly spent set, the last two codes, the last code, and an empty set. The factor
 * section is hidden in each instance so the page compares only the part under review.</p>
 *
 * <p>This is a throwaway demo, not production code. It exists so the warning treatment can be
 * inspected without creating accounts, enrolling factors and spending ten codes by hand.</p>
 *
 * @since 1.20.5
 */
@Profile("development")
@Route(value = "test-view/recovery-codes", layout = LandingPageLayout.class)
@UIScope
@AnonymousAllowed
@Component
@PageTitle("Recovery codes · state gallery")
public class RecoveryCodeStateDemo extends Div {

  public RecoveryCodeStateDemo() {
    // The shell's enrolment prompt is mounted by LandingPageLayout. Remembering the empty set here
    // makes it render the same banner the user sees after redeeming the last recovery code.
    RecoveryCodeCountNotice.remember(0);

    addClassName("recovery-code-state-demo");
    getStyle().set("padding", "var(--lumo-space-xl)");
    getStyle().set("max-width", "80rem");
    getStyle().set("margin", "0 auto");

    H2 title = new H2("Recovery codes — state gallery");
    Paragraph introduction = new Paragraph(
        "The banner above is the shell notice shown after the last recovery code is used. The "
            + "factor section is hidden below so the recovery-code section can be compared on its "
            + "own. The warning treatment starts when an account has one or no codes left.");
    introduction.getStyle().set("color", "var(--lumo-secondary-text-color)");

    VerticalLayout gallery = new VerticalLayout();
    gallery.setPadding(false);
    gallery.setSpacing(true);
    gallery.add(
        state("All 10 recovery codes available", "A freshly generated set.", 10),
        state("2 of 10 recovery codes used", "Eight codes remain.", 8),
        state("Only 2 recovery codes remaining", "The set is getting thin.", 2),
        state("Only 1 recovery code remaining", "The warning treatment is active.", 1),
        state("No recovery codes remaining", "The warning treatment is active and the set is empty.",
            0));

    add(title, introduction, gallery);
  }

  /**
   * One labelled example of the component.
   *
   * @param title     what the state demonstrates
   * @param detail    the count in words
   * @param remaining unused recovery codes to render
   * @return the labelled demo block
   */
  private static Div state(String title, String detail, int remaining) {
    Div section = new Div();
    section.getStyle().set("border-top", "1px solid var(--lumo-contrast-10pct)");
    section.getStyle().set("padding-top", "var(--lumo-space-l)");

    H3 heading = new H3(title);
    heading.getStyle().set("margin-bottom", "var(--lumo-space-xs)");
    Paragraph description = new Paragraph(detail);
    description.getStyle().set("margin-top", "0");
    description.getStyle().set("color", "var(--lumo-secondary-text-color)");

    section.add(heading, description, componentFor(remaining));
    return section;
  }

  /**
   * Builds an enrolled account's component and hides the factor section.
   *
   * @param remaining unused recovery codes passed to the component's real renderer
   * @return the configured component
   */
  private static TwoFactorAuthenticationComponent componentFor(int remaining) {
    TwoFactorAuthenticationComponent component = new TwoFactorAuthenticationComponent();
    component.setPolicyMode(MfaPolicyMode.OPTIONAL);
    component.setFactors(List.of(demoFactor()), new HashMap<>());
    component.setRecoveryCodeCount(remaining);

    // The gallery is about the recovery-code section. getChildren() follows insertion order, and the
    // factor section is added first in the component's constructor.
    component.getChildren().findFirst().ifPresent(factorSection -> factorSection.setVisible(false));
    return component;
  }

  private static SecondFactor demoFactor() {
    byte[] ciphertext = new byte[32];
    String encoded = Base64.getEncoder().encodeToString(ciphertext);
    return SecondFactor.enrolTotp("demo-user", ProtectedSecret.ofBase64(encoded),
        "Authenticator app", Instant.now());
  }
}
