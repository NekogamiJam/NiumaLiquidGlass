/*
 * SPDX-FileCopyrightText: 2015 - 2026 Rime community
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.osfans.trime.ime.keyboard

import io.kotest.core.spec.style.BehaviorSpec
import io.kotest.matchers.shouldBe

/**
 * Pure geometry rules of the optional scrollable left side column: the visible
 * count clamps into 1..itemCount, and one item divides the strip height evenly
 * with a one-pixel floor.
 */
class NiumaSideColumnPolicyTest :
    BehaviorSpec({
        Given("a visible count clamped into 1..itemCount") {
            When("the configured count is within range") {
                Then("it is kept") {
                    NiumaSideColumnPolicy.visibleCount(3, 8) shouldBe 3
                }
            }

            When("the configured count exceeds the items") {
                Then("it is clamped to the item count") {
                    NiumaSideColumnPolicy.visibleCount(9, 4) shouldBe 4
                }
            }

            When("the configured count is zero or negative") {
                Then("it is clamped to one") {
                    NiumaSideColumnPolicy.visibleCount(0, 4) shouldBe 1
                    NiumaSideColumnPolicy.visibleCount(-2, 4) shouldBe 1
                }
            }

            When("there are no items") {
                Then("the count is zero") {
                    NiumaSideColumnPolicy.visibleCount(4, 0) shouldBe 0
                    NiumaSideColumnPolicy.visibleCount(4, -1) shouldBe 0
                }
            }
        }

        Given("an item height dividing the strip height") {
            When("the height divides evenly") {
                Then("the quotient is used") {
                    NiumaSideColumnPolicy.itemHeight(400, 4) shouldBe 100
                }
            }

            When("the height does not divide evenly") {
                Then("the integer quotient is used") {
                    NiumaSideColumnPolicy.itemHeight(450, 4) shouldBe 112
                }
            }

            When("the strip height is zero") {
                Then("the one-pixel floor is kept") {
                    NiumaSideColumnPolicy.itemHeight(0, 4) shouldBe 1
                }
            }

            When("the visible count is zero or negative") {
                Then("the height is zero") {
                    NiumaSideColumnPolicy.itemHeight(400, 0) shouldBe 0
                    NiumaSideColumnPolicy.itemHeight(400, -1) shouldBe 0
                }
            }
        }
    })
