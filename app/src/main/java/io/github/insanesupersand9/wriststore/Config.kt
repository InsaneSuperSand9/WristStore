package io.github.insanesupersand9.wriststore

object Config {
    /**
     * Where the GitHub Action publishes the list of Wear OS apps.
     * Set it to your GitHub Pages address after the first workflow run:
     * https://<login>.github.io/<repo>/wear-index.json
     */
    /** Wrist Store's own package in release builds (debug builds add ".debug"). */
    const val SELF_PACKAGE = "io.github.insanesupersand9.wriststore"

    const val INDEX_URL = "https://insanesupersand9.github.io/WristStore/wear-index.json"
}
