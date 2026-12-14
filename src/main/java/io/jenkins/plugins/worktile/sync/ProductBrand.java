package io.jenkins.plugins.worktile.sync;

/**
 * Log/UI brand for dual entry points. WT* and PC* facades pick one; sync logic is shared.
 */
public enum ProductBrand {
    PINGCODE("pingcode"),
    WORKTILE("worktile");

    private final String label;

    ProductBrand(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
