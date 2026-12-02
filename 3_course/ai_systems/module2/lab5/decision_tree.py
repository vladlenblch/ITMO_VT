import numpy as np


class Node:
    def __init__(self, y):
        self.feature = None
        self.prediction = int(y.mode().iloc[0])
        self.probability = y.mean()
        self.children = {}


class DecisionTree:
    def fit(self, X, y):
        X = X.reset_index(drop=True)
        y = y.reset_index(drop=True)
        self.tree = self._build(X, y, X.columns.tolist())

    def _entropy(self, y):
        probabilities = y.value_counts(normalize=True).to_numpy()
        return -np.sum(probabilities * np.log2(probabilities))

    def _gain(self, X, y, feature):
        gain = self._entropy(y)

        for value in X[feature].unique():
            mask = X[feature] == value
            gain -= mask.mean() * self._entropy(y[mask])

        return gain

    def _build(self, X, y, features):
        node = Node(y)

        if y.nunique() == 1 or len(features) == 0:
            return node

        gains = {
            feature: self._gain(X, y, feature)
            for feature in features
        }
        node.feature = max(gains, key=gains.get)

        if gains[node.feature] == 0:
            node.feature = None
            return node

        remaining_features = [
            feature for feature in features if feature != node.feature
        ]

        for value in X[node.feature].unique():
            mask = X[node.feature] == value
            node.children[value] = self._build(
                X.loc[mask, remaining_features],
                y.loc[mask],
                remaining_features
            )

        return node

    def _predict_one(self, row):
        node = self.tree

        while node.feature is not None:
            value = row[node.feature]

            if value not in node.children:
                break

            node = node.children[value]

        return node.prediction, node.probability

    def _predict(self, X, value):
        return np.array([
            self._predict_one(row)[value]
            for _, row in X.iterrows()
        ])

    def predict(self, X):
        return self._predict(X, 0)

    def predict_proba(self, X):
        return self._predict(X, 1)
