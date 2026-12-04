package io.github.zopulus.coogle;

import androidx.annotation.StringRes;
import java.io.IOException;

/** User-facing operational failure backed by a localized string resource. */
final class UserException extends IOException {
    @StringRes final int messageRes;

    UserException(@StringRes int messageRes) {
        super(String.valueOf(messageRes));
        this.messageRes = messageRes;
    }

    UserException(@StringRes int messageRes, Throwable cause) {
        super(String.valueOf(messageRes), cause);
        this.messageRes = messageRes;
    }
}
