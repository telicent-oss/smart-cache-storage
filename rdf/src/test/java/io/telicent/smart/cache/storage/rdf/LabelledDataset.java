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

import io.telicent.smart.cache.storage.labels.LabelsStore;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.out.NodeFmtLib;
import org.apache.jena.sparql.core.Quad;
import org.apache.jena.sparql.core.mem.DatasetGraphInMemory;

import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Optional;

public class LabelledDataset extends DatasetGraphInMemory implements DatasetGraphLabelled {

    private final LabelsStore labels;
    private final byte[] defaultLabel;

    public LabelledDataset(LabelsStore labelsStore, byte[] defaultLabel) {
        this.labels = labelsStore;
        this.defaultLabel = defaultLabel;
    }

    @Override
    public Node labelsGraphName() {
        return NodeFactory.createURI("urn:smart-caches:test");
    }

    @Override
    public void addLabels(Collection<Quad> quads, byte[] labels) {
        long labelId = this.labels.idForLabel(labels);
        for (Quad q : quads) {
            this.labels.setLabel(NodeFmtLib.strNQ(q).getBytes(StandardCharsets.UTF_8), labelId);
        }
    }

    @Override
    public void addLabelsGraph(Graph labels) {
        throw new RuntimeException("Not implemented");
    }

    @Override
    public void removeLabels(Quad quad) {
        throw new RuntimeException("Not implemented");
    }

    @Override
    public byte[] labelForQuad(Quad quad) {
        return this.labels.getLabelAsBytes(NodeFmtLib.strNQ(quad).getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public byte[] defaultLabel() {
        return this.defaultLabel;
    }

    @Override
    public Optional<LabelsStore> labelsStore() {
        return Optional.of(this.labels);
    }
}
