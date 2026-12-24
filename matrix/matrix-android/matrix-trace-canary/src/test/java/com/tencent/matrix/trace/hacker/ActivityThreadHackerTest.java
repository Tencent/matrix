/*
 * Tencent is pleased to support the open source community by making wechat-matrix available.
 * Copyright (C) 2018 THL A29 Limited, a Tencent company. All rights reserved.
 * Licensed under the BSD 3-Clause License (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://opensource.org/licenses/BSD-3-Clause
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.tencent.matrix.trace.hacker;

import com.tencent.matrix.trace.hacker.ActivityThreadHacker.LaunchActivityDetector;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class ActivityThreadHackerTest {
    private final Transaction transaction = new Transaction();

    @Test
    public void detectsLaunchAfterOtherTransactionItems() {
        transaction.items = Arrays.asList(new Object(), new LaunchActivityItem(), new Object());
        assertTrue(new LaunchActivityDetector(Transaction.class, 35).hasLaunchActivity(transaction));
    }

    @Test
    public void usesCallbacksBeforeAndroid15() {
        transaction.items = Collections.emptyList();
        transaction.callbacks = Collections.singletonList(new LaunchActivityItem());
        assertTrue(new LaunchActivityDetector(Transaction.class, 34).hasLaunchActivity(transaction));
    }

    @Test
    public void fallsBackOnlyWhenTransactionItemsAreNull() {
        LaunchActivityDetector detector = new LaunchActivityDetector(Transaction.class, 35);
        transaction.callbacks = Arrays.asList(new Object(), new LaunchActivityItem());
        assertTrue(detector.hasLaunchActivity(transaction));

        transaction.items = Collections.emptyList();
        assertFalse(detector.hasLaunchActivity(transaction));
    }

    @Test
    public void ignoresTransactionsWithoutLaunch() {
        LaunchActivityDetector detector = new LaunchActivityDetector(Transaction.class, 36);
        assertFalse(detector.hasLaunchActivity(transaction));
        transaction.items = Arrays.asList(null, new Object());
        assertFalse(detector.hasLaunchActivity(transaction));
    }

    private static final class Transaction {
        List<?> items;
        List<?> callbacks;

        public List<?> getTransactionItems() {
            return items;
        }

        public List<?> getCallbacks() {
            return callbacks;
        }
    }
}

// Match the framework class name without depending on hidden Android classes.
final class LaunchActivityItem {
}
