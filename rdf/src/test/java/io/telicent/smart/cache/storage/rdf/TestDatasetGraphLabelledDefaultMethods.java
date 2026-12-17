/**
 * Copyright (C) Telicent Ltd
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.telicent.smart.cache.storage.rdf;

import io.telicent.smart.cache.storage.labels.MemoryLabelsStore;
import org.apache.commons.collections4.MapUtils;
import org.testng.Assert;
import org.testng.annotations.Test;

public class TestDatasetGraphLabelledDefaultMethods {

    @Test
    public void givenImplementationThatDoesNotOverrideDefaultMethods_whenGettingMetrics_thenEmpty() {
        // Given
        LabelledDataset labelledDataset = new LabelledDataset(new MemoryLabelsStore(), new byte[0]);

        // When and Then
        Assert.assertTrue(MapUtils.isEmpty(labelledDataset.labelsMetrics()));
    }
}
