import numpy as np


class KNN:
    def __init__(self, k=5):
        self.k = k

    def fit(self, X, y):
        self.X_train = np.array(X)
        self.y_train = np.array(y)

    def predict(self, X):
        preds = []

        for x in np.array(X):
            distances = np.sqrt(np.sum((self.X_train - x) ** 2, axis=1))

            nearest = np.argsort(distances)[:self.k]
            labels = self.y_train[nearest]

            pred = np.bincount(labels).argmax()

            preds.append(pred)

        return np.array(preds)

    def score(self, X, y):
        preds = self.predict(X)
        return np.mean(preds == np.array(y))
