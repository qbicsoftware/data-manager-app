package life.qbic.datamanager.views.account;

import static java.util.Objects.requireNonNull;

import com.vaadin.flow.component.html.Anchor;
import com.vaadin.flow.component.html.AttachmentType;
import com.vaadin.flow.component.html.Div;
import com.vaadin.flow.component.html.Paragraph;
import com.vaadin.flow.component.html.Span;
import com.vaadin.flow.component.icon.VaadinIcon;
import com.vaadin.flow.server.streams.DownloadHandler;
import com.vaadin.flow.server.streams.DownloadResponse;
import java.io.ByteArrayInputStream;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import life.qbic.datamanager.views.general.CopyToClipboardButton;
import life.qbic.datamanager.views.general.dialog.AppDialog;
import life.qbic.datamanager.views.general.dialog.DialogBody;
import life.qbic.datamanager.views.general.dialog.DialogFooter;
import life.qbic.datamanager.views.general.dialog.DialogHeader;
import life.qbic.identity.application.mfa.RecoveryCodeSet;

/**
 * <b>Shows a freshly generated recovery-code set, once (AUTH-R-03)</b>
 *
 * <p>The {@link RecoveryCodeSet} it receives is the only place the plaintext codes ever exist. The
 * dialog therefore has a single "I have saved them" action and no cancel path: whether the user copied
 * the codes is not something the application can verify, so the only honest exit is the acknowledgment.
 * The codes are not stored in this component beyond the render, and nothing here writes them to a log,
 * a notification or the URL.</p>
 *
 * <p>Because ten hand-transcribed codes are the most likely way to lose the only reset-free path into
 * the account (the helpdesk cannot reset by e-mail), the sheet offers two mechanical ways out: copy
 * the whole sheet to the clipboard, or download it as a plain-text file to print or file away. Both
 * render the same text, and neither is stored server-side — the text exists only in this component
 * and in the response body of one download.</p>
 *
 * @since 1.0.0
 */
public class RecoveryCodesDialog extends Div {

  @Serial
  private static final long serialVersionUID = 1L;

  /** Deliberately UTC and unambiguous: a sheet found months later should not need a timezone guess. */
  private static final DateTimeFormatter SHEET_TIMESTAMP =
      DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'").withZone(ZoneOffset.UTC);

  private static final DateTimeFormatter FILE_DATE =
      DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);

  private static final DateTimeFormatter COPY_CONFIRMATION_TIME =
      DateTimeFormatter.ofPattern("HH:mm:ss");

  private static final String FILE_PREFIX = "data-manager-recovery-codes-";

  /**
   * Why the sheet is on screen, which decides how hard the warning is.
   *
   * @since 1.0.0
   */
  public enum Reason {
    /**
     * Shown at the end of the login-time enrolment, <b>before the factor exists</b>. The user may not
     * cancel: this is the only moment at which they are guaranteed to be looking, and the codes are the
     * only self-service way back in.
     */
    FIRST_FACTOR,
    /**
     * Shown from the settings page, where the factor already exists and only a new code set is pending.
     * The user can back out.
     */
    REGENERATED
  }

  private final AppDialog dialog;
  private final java.util.List<com.vaadin.flow.component.ComponentEventListener<CodesSavedEvent>>
      savedListeners = new java.util.ArrayList<>();

  /** Whether the user pressed "I have saved them". False also after a refresh, which is the point. */
  private boolean acknowledged;

  /**
   * @param codeSet      the one-time plaintext set, straight from generation
   * @param accountEmail the account the codes belong to, so a printed sheet is identifiable
   */
  public RecoveryCodesDialog(RecoveryCodeSet codeSet, String accountEmail) {
    this(codeSet, accountEmail, Reason.REGENERATED);
  }

  /**
   * @param codeSet      the one-time plaintext set, straight from generation
   * @param accountEmail the account the codes belong to, so a printed sheet is identifiable
   * @param reason       why the sheet is shown; decides whether backing out is allowed and how loudly
   *                     the lockout consequence is stated
   */
  public RecoveryCodesDialog(RecoveryCodeSet codeSet, String accountEmail, Reason reason) {
    requireNonNull(codeSet, "codeSet must not be null");
    requireNonNull(accountEmail, "accountEmail must not be null");
    requireNonNull(reason, "reason must not be null");
    // Two sheets, two states, and they are decided by the reason: an enrolment sheet (the factor was
    // just confirmed, so the account is already protected) and a regeneration sheet (the account keeps
    // working throughout). Both enrolment entry points — registration and settings — now commit the
    // factor before the sheet opens, so they share one sentence again.
    boolean enrolment = reason == Reason.FIRST_FACTOR;

    dialog = AppDialog.medium();
    DialogHeader.with(dialog, enrolment ? "Save your recovery codes" : "Recovery codes");

    Paragraph warning = new Paragraph(warningFor(reason, enrolment));

    Div body = new Div(warning);
    if (reason != Reason.REGENERATED) {
      // A marker rather than a sentence: the warning paragraph already says it in words, and this is
      // what someone skimming the sheet will actually see. Amber, not red — the red is reserved for the
      // consequence below, which is the part that matters.
      Span marker = new Span("Only shown once");
      marker.addClassName("mfa-recovery-marker");
      warning.getElement().insertChild(0, marker.getElement());

      Paragraph lockout = new Paragraph(firstFactorLockoutWarning());
      lockout.addClassName("mfa-recovery-lockout");
      body.add(lockout);
    }

    Span account = new Span("Account: " + accountEmail);
    account.addClassName("mfa-recovery-account");

    Div grid = new Div();
    grid.addClassName("mfa-recovery-grid");
    codeSet.formattedCodes().forEach(code -> {
      Span span = new Span(code);
      span.addClassName("mfa-recovery-code");
      grid.add(span);
    });

    Div actions = new Div();
    actions.addClassName("mfa-recovery-actions");
    // Invisible, but not silent: the check mark tells the eye, this tells a screen reader. It is a
    // sibling of the buttons, never a state of them, and it carries a time stamp so repeated copies
    // are announced each time instead of being swallowed as "the same text again".
    Span copyStatus = new Span();
    copyStatus.addClassName("mfa-recovery-feedback");
    copyStatus.getElement().setAttribute("role", "status");
    copyStatus.getElement().setAttribute("aria-live", "polite");
    actions.add(copyAction(codesAsText(codeSet, accountEmail), copyStatus, reason),
        downloadAction(codeSet, accountEmail), copyStatus);

    body.add(account, grid, actions);
    body.addClassName("mfa-recovery-body");
    DialogBody.withoutUserInput(dialog, body);

    // The first-factor sheet has no way out but the acknowledgement. Whether the user copied the
    // codes is not something the application can verify, so the only honest exit is "I have saved
    // them" — and offering a cancel would let the one guaranteed moment pass silently.
    DialogFooter.withConfirmOnly(dialog, confirmLabel(reason));
    dialog.registerConfirmAction(() -> {
      acknowledged = true;
      dialog.close();
      // Fired for the login-time enrolment page, which must not create a session before the user has
      // acknowledged the only copy of these codes. The settings page has no listener, so it behaves
      // exactly as before.
      savedListeners.forEach(listener ->
          listener.onComponentEvent(new CodesSavedEvent(this, false)));
    });
  }

  /**
   * The opening sentence, chosen from what has actually happened.
   *
   * <p>Three flows reach this sheet and they are not in the same state. Saying &ldquo;your app is set
   * up&rdquo; when the factor is still pending tells the user the important part is done, which is the
   * belief that makes someone close the tab — and the codes exist nowhere else. So each state gets a
   * sentence that is true in it.</p>
   *
   * @param reason    why the sheet is shown
   * @param enrolment whether this sheet follows a completed enrolment
   * @return the sentence to render above the codes
   */
  static String warningFor(Reason reason, boolean enrolment) {
    if (reason == Reason.REGENERATED) {
      return "These codes are shown only once. Each code works one time. Download or copy them and keep "
          + "them somewhere safe — anyone with a code can sign in.";
    }
    if (!enrolment) {
      // Registration: nothing is durable yet. Saying so is also the honest explanation for why the
      // button matters — the account finishes setup when they acknowledge.
      // The enrolment is already complete at this point (the confirmed factor decided it), so this
      // sentence must not claim otherwise. What it has to do is make the loss concrete.
      return "Your account is now protected by your authenticator app. Save these recovery codes before "
          + "you continue.";
    }
    return "Your authenticator app is set up. Before you finish, save these recovery codes.";
  }

  /**
   * The acknowledgement button.
   *
   * <p>On the sheet that completes the enrolment, the label names the action that finishes setup rather
   * than merely reporting a fact — it is the last sentence the user reads before the codes disappear.</p>
   *
   * @param reason why the sheet is shown
   * @return the button label
   */
  static String confirmLabel(Reason reason) {
    return switch (reason) {
      case FIRST_FACTOR -> "I have saved my recovery codes";
      case REGENERATED -> "I have saved them";
    };
  }

  /**
   * The one sentence on the first-factor sheet that decides whether the user keeps the codes.
   *
   * <p>Two things and no more: losing both means no self-service way in, and the helpdesk can help
   * only after verifying identity in person. The second half is what stops "contact support" reading as
   * "they will reset it by mail", which is the path the milestone forbids.</p>
   *
   * <p>A third sentence — "There is no e-mail link that skips the second step" — was removed on review:
   * it named a mechanism the reader was not considering, and the in-person sentence already closes that
   * door without inviting the thought. The guarantee is unchanged; only the words are.</p>
   *
   * <p>Tested in {@code RecoveryCodesDialogSpec}: the wording is a security statement, not styling,
   * so it is pinned rather than left to drift.</p>
   *
   * @return the warning text shown right after the first factor is confirmed
   */
  static String firstFactorLockoutWarning() {
    return "If you lose access to your app and these codes, you cannot sign in by yourself. Your QBiC "
        + "contact can only help after verifying who you are in person.";
  }

  public void open() {
    dialog.open();
  }

  /**
   * @return {@code true} only if the user pressed "I have saved them"
   *
   * <p>False means the sheet was closed some other way — most often a browser refresh, or a navigate
   * away, both of which discard the dialog and with it the only copy of the codes. The page cannot
   * prevent that, but it can stop being silent about it (MFA-91).</p>
   */
  public boolean isAcknowledged() {
    return acknowledged;
  }

  /**
   * <b>"Your recovery codes were not saved."</b>
   *
   * <p>The sentence the QA run found missing (MFA-91): the user can refresh without pressing "I have
   * saved my keys" and the codes are never shown again, with nothing said. Three facts belong in the
   * notice and nothing else:</p>
   *
   * <ul>
   *   <li>the codes are gone — do not imply they can be looked up, because the application stores only
   *       hashes (AUTH-R-03);</li>
   *   <li>what that costs: without them, losing the app means no self-service sign-in;</li>
   *   <li>the one action that still exists: generate a new set, which retires whatever was lost.</li>
   * </ul>
   *
   * <p>There is deliberately no mention of e-mail. "Ask support and they will mail you a link" is the
   * cheapest way past a factor, and the milestone forbids mailbox control becoming the identity proof
   * (ADR 0011 B1). A notice that names it would teach exactly the wrong next step.</p>
   *
   * @return the notice shown on the two-factor settings page after an unacknowledged sheet
   */
  public static String unacknowledgedCodesNotice() {
    return "Your recovery codes were not saved. They cannot be shown again — the application keeps "
        + "only their hashes. If you lose access to your authenticator app without them, you cannot "
        + "sign in by yourself. Generate a new set now and store it somewhere safe.";
  }

  /**
   * Registers a listener that runs when the user acknowledges the sheet.
   *
   * <p>The acknowledgement is not a promise the codes were saved — the application cannot know that —
   * but it is the last moment at which the user is guaranteed to be looking at them. A caller that
   * grants something irreversible afterwards (a session) waits for exactly this.</p>
   *
   * @param listener called after the sheet closes
   * @return a registration that removes the listener again
   */
  public com.vaadin.flow.shared.Registration addCodesSavedListener(
      com.vaadin.flow.component.ComponentEventListener<CodesSavedEvent> listener) {
    requireNonNull(listener, "listener must not be null");
    savedListeners.add(listener);
    return () -> savedListeners.remove(listener);
  }

  /**
   * <b>The user acknowledged the recovery-code sheet.</b>
   *
   * @since 1.0.0
   */
  public static class CodesSavedEvent
      extends com.vaadin.flow.component.ComponentEvent<RecoveryCodesDialog> {

    @Serial
    private static final long serialVersionUID = 1L;

    public CodesSavedEvent(RecoveryCodesDialog source, boolean fromClient) {
      super(source, fromClient);
    }
  }

  /**
   * Copies the whole sheet, not only the bare codes: the account and the timestamp are what make a
   * pasted sheet usable later, and a password-manager entry benefits from the same context.
   *
   * <p>A {@link CopyToClipboardButton}, not the icon-switching
   * {@link life.qbic.datamanager.views.general.CopyToClipBoardComponent}: the latter left this action
   * looking used up after one click on a deployment. See the button's class documentation.</p>
   */
  private static CopyToClipboardButton copyAction(String sheetText, Span copyStatus, Reason reason) {
    CopyToClipboardButton copyAll = new CopyToClipboardButton("Copy all codes");
    copyAll.addClassName("mfa-recovery-action");
    // Kept as an icon-plus-label link, deliberately. An earlier revision promoted it to a filled button
    // to look more urgent; it competed with the acknowledgement for attention, which is the one action
    // that must be unmistakable on this sheet.
    copyAll.getElement().setAttribute("title",
        "Copies the codes, the account and the generation time");
    copyAll.addClickListener(event -> {
      copyAll.copy(sheetText);
      // The visible confirmation is the button's own check mark, which the browser sets and clears
      // (see CopyToClipboardButton). This line exists for screen readers only.
      copyStatus.setText("Copied to the clipboard at "
          + LocalTime.now().format(COPY_CONFIRMATION_TIME) + ".");
    });
    return copyAll;
  }

  /**
   * The download is a plain {@link Anchor} with a {@link DownloadHandler}: no round trip, no
   * JavaScript, so it behaves the same in every browser and for keyboard users.
   */
  private static Anchor downloadAction(RecoveryCodeSet codeSet, String accountEmail) {
    byte[] content = codesAsText(codeSet, accountEmail).getBytes(StandardCharsets.UTF_8);
    String fileName = fileName(codeSet);
    DownloadHandler handler = DownloadHandler.fromInputStream(event -> new DownloadResponse(
        new ByteArrayInputStream(content), fileName, "text/plain;charset=UTF-8", content.length));

    Anchor download = new Anchor();
    download.setHref(handler, AttachmentType.DOWNLOAD);
    download.add(VaadinIcon.DOWNLOAD.create(), new Span("Download as text file"));
    download.addClassName("mfa-recovery-action");
    return download;
  }

  /**
   * Renders the set as the sheet that is copied and downloaded.
   *
   * <p>Deliberately plain ASCII with {@code \n} line endings: the file is opened in whatever editor
   * or printer a user has, and a mangled dash is a support ticket on a break-glass path.</p>
   *
   * @param codeSet      the one-time plaintext set
   * @param accountEmail the account the codes belong to
   * @return the complete text of the sheet
   */
  static String codesAsText(RecoveryCodeSet codeSet, String accountEmail) {
    requireNonNull(codeSet, "codeSet must not be null");
    requireNonNull(accountEmail, "accountEmail must not be null");

    StringBuilder sheet = new StringBuilder();
    sheet.append("Data Manager - recovery codes\n");
    sheet.append("Account: ").append(accountEmail).append('\n');
    sheet.append("Generated: ").append(SHEET_TIMESTAMP.format(codeSet.generatedAt())).append('\n');
    sheet.append('\n');
    sheet.append("Each code works once, instead of a code from your authenticator app.\n");
    sheet.append("Anyone who has a code can sign in to this account.\n");
    sheet.append("Keep this file in a password manager and delete it once the codes are stored.\n");
    sheet.append('\n');
    List<String> codes = codeSet.formattedCodes();
    for (int index = 0; index < codes.size(); index++) {
      // Right-aligned numbers keep the printed column straight for a set of ten.
      sheet.append("%2d. %s\n".formatted(index + 1, codes.get(index)));
    }
    sheet.append('\n');
    sheet.append("New device? Sign in with one code, then set up the authenticator app again\n");
    sheet.append("under Settings > Two-factor authentication. A used code stays used.\n");
    return sheet.toString();
  }

  /**
   * @param codeSet the set the file belongs to
   * @return a dated file name, so a second set does not silently overwrite a kept first one
   */
  static String fileName(RecoveryCodeSet codeSet) {
    requireNonNull(codeSet, "codeSet must not be null");
    return FILE_PREFIX + FILE_DATE.format(codeSet.generatedAt()) + ".txt";
  }
}
